package com.limitflow.mfarmer.listener;

import com.limitflow.mfarmer.MFarmer;
import com.limitflow.mfarmer.config.CropConfig;
import com.limitflow.mfarmer.utils.Message;
import com.limitflow.mfarmer.utils.Region;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class BreakBlock implements Listener {

    private final MFarmer plugin;

    private Sound cachedSound = Sound.ENTITY_ITEM_PICKUP;
    private Sound cachedRestoreSound = Sound.BLOCK_CROP_BREAK;
    private Particle cachedRestoreParticle = Particle.VILLAGER_HAPPY;

    private record BlockKey(String world, int x, int y, int z) {}
    private final Map<BlockKey, BukkitTask> restoreTasks = new ConcurrentHashMap<>();

    public BreakBlock(MFarmer plugin) {
        this.plugin = plugin;
        refreshSoundCache();
    }

    public void refreshSoundCache() {
        try {
            cachedSound = Sound.valueOf(plugin.getConfigCache().getSoundType().toUpperCase());
        } catch (IllegalArgumentException e) {
            cachedSound = Sound.ENTITY_ITEM_PICKUP;
        }
        try {
            cachedRestoreSound = Sound.valueOf(plugin.getConfigCache().getRestoreSound().toUpperCase());
        } catch (IllegalArgumentException e) {
            cachedRestoreSound = Sound.BLOCK_CROP_BREAK;
        }
        try {
            String particleName = plugin.getConfigCache().getRestoreParticle().toUpperCase();
            if (particleName.equals("HAPPY_VILLAGER")) particleName = "VILLAGER_HAPPY";
            cachedRestoreParticle = Particle.valueOf(particleName);
        } catch (IllegalArgumentException e) {
            cachedRestoreParticle = Particle.VILLAGER_HAPPY;
        }
    }

    public void cleanup() {
        restoreTasks.values().forEach(t -> { if (!t.isCancelled()) t.cancel(); });
        restoreTasks.clear();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        plugin.getBackpackManager().preloadPlayer(uuid);
        plugin.getBoostManager().loadPlayerBoost(uuid);
        plugin.getStatsManager().preload(uuid);
        plugin.getQuestManager().preload(uuid);
        plugin.getAutoSalaryManager().preload(uuid);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        plugin.getBackpackManager().removeData(uuid);
        plugin.getBoostManager().unloadPlayerBoost(uuid);
        plugin.getStatsManager().unload(uuid);
        plugin.getQuestManager().unload(uuid);
        plugin.getStreakManager().unload(uuid);
        plugin.getAutoSalaryManager().unload(uuid);
        plugin.getMenu().onClose(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onBlockBreak(BlockBreakEvent event) {
        Block block = event.getBlock();

        CropConfig cropConfig = plugin.getConfigCache().getCropConfig(block.getType());
        if (cropConfig == null) return;

        if (!(block.getBlockData() instanceof Ageable ageable)) return;
        if (ageable.getAge() < ageable.getMaximumAge()) return;

        Player player = event.getPlayer();
        if (!player.hasPermission("mfarmer.use")) return;
        if (!Region.isInRegion(block.getLocation(), plugin.getConfigCache().getRegionsLower())) return;

        event.setCancelled(true);

        UUID uuid = player.getUniqueId();

        if (plugin.getBackpackManager().isFull(uuid)) {
            player.sendMessage(plugin.getConfigCache().getMessage("backpack_full"));
            plugin.getAutoSalaryManager().tryOnFull(player);
            return;
        }

        plugin.getBackpackManager().addItem(uuid, block.getType());
        plugin.getFarmEvent().recordHarvest(uuid, 1);
        plugin.getStatsManager().recordHarvest(uuid, block.getType(), 1);
        plugin.getQuestManager().onHarvest(uuid, block.getType(), 1);
        plugin.getStreakManager().recordHarvest(uuid);

        int amount = plugin.getBackpackManager().getAmount(uuid);
        int totalCapacity = plugin.getBackpackManager().getTotalCapacity(uuid);

        String actionBar = plugin.getConfigCache().getMessage("collect")
                .replace("{amount}", String.valueOf(amount))
                .replace("{capacity}", String.valueOf(totalCapacity))
                .replace("{crop}", cropConfig.displayName());

        if (plugin.getFarmEvent().isActive()) {
            actionBar += plugin.getConfigCache().getMessage("event_collect_suffix",
                    " &d[x" + plugin.getFarmEvent().getMultiplier() + " ИВЕНТ]")
                    .replace("{multiplier}", String.valueOf(plugin.getFarmEvent().getMultiplier()));
        }

        if (plugin.getConfigCache().isStreakEnabled()) {
            int streak = plugin.getStreakManager().getStreak(uuid);
            if (plugin.getStreakManager().isBonusActive(uuid)) {
                actionBar += plugin.getConfigCache().getMessage("streak_active_suffix",
                        " &6[Серия x{multiplier}]")
                        .replace("{multiplier}", String.valueOf(plugin.getConfigCache().getStreakBonusMultiplier()));
            } else {
                actionBar += plugin.getConfigCache().getMessage("streak_progress_suffix",
                        " &7[Серия: {streak}/{threshold}]")
                        .replace("{streak}", String.valueOf(streak))
                        .replace("{threshold}", String.valueOf(plugin.getConfigCache().getStreakThreshold()));
            }
        }

        Message.sendActionBar(player, actionBar);
        player.playSound(player.getLocation(), cachedSound,
                plugin.getConfigCache().getSoundVolume(),
                plugin.getConfigCache().getSoundPitch());

        handleBlockRestore(block, ageable);
        plugin.getAutoSalaryManager().tryOnFull(player);
        plugin.getMenu().refreshIfOpen(player);
    }

    private BlockKey toKey(Block block) {
        Location l = block.getLocation();
        return new BlockKey(l.getWorld().getName(), l.getBlockX(), l.getBlockY(), l.getBlockZ());
    }

    private void handleBlockRestore(Block block, Ageable ageable) {
        BlockKey key = toKey(block);
        BukkitTask existing = restoreTasks.remove(key);
        if (existing != null && !existing.isCancelled()) existing.cancel();

        var material = block.getType();
        long delay = plugin.getConfigCache().getRestoreDelay();

        ageable.setAge(0);
        block.setBlockData(ageable);

        BukkitTask task = plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            restoreTasks.remove(key);
            if (block.getType() != material) return;
            if (!(block.getBlockData() instanceof Ageable current)) return;
            current.setAge(current.getMaximumAge());
            block.setBlockData(current);
            playRestoreFx(block.getLocation().add(0.5, 0.8, 0.5));
        }, Math.max(1, delay) * 20L);

        restoreTasks.put(key, task);
    }

    private void playRestoreFx(Location loc) {
        if (!plugin.getConfigCache().isRestoreFxEnabled()) return;
        loc.getWorld().spawnParticle(
                cachedRestoreParticle,
                loc,
                plugin.getConfigCache().getRestoreParticleCount(),
                0.25, 0.15, 0.25, 0.01);
        loc.getWorld().playSound(loc, cachedRestoreSound,
                plugin.getConfigCache().getRestoreSoundVolume(),
                plugin.getConfigCache().getRestoreSoundPitch());
    }
}
