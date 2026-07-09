package com.limitflow.mfarmer.autosalary;

import com.limitflow.mfarmer.MFarmer;
import com.limitflow.mfarmer.salary.SalaryService;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class AutoSalaryManager {

    private final MFarmer plugin;
    private BukkitTask timer;

    private final Map<UUID, Boolean> autoSellPref = new ConcurrentHashMap<>();

    public AutoSalaryManager(MFarmer plugin) {
        this.plugin = plugin;
        restart();
    }

    public void restart() {
        if (timer != null) {
            timer.cancel();
            timer = null;
        }
        int interval = plugin.getConfigCache().getAutoSalaryInterval();
        if (interval <= 0) return;

        long ticks = interval * 20L;
        timer = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player player : Bukkit.getOnlinePlayers()) {
                UUID uuid = player.getUniqueId();
                if (!isEnabledFor(uuid)) continue;
                if (plugin.getBackpackManager().getAmount(uuid) <= 0) continue;
                SalaryService.payAuto(plugin, player);
            }
        }, ticks, ticks);
    }

    public void tryOnFull(Player player) {
        if (!plugin.getConfigCache().isAutoSalaryOnFull()) return;
        if (!isEnabledFor(player.getUniqueId())) return;
        if (!plugin.getBackpackManager().isFull(player.getUniqueId())) return;
        SalaryService.payAuto(plugin, player);
    }

    public void preload(UUID uuid) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            boolean enabled = plugin.getDatabase().loadAutoSell(uuid);
            autoSellPref.put(uuid, enabled);
        });
    }

    public void unload(UUID uuid) {
        autoSellPref.remove(uuid);
    }

    public boolean isEnabledFor(UUID uuid) {
        return autoSellPref.getOrDefault(uuid, true);
    }

    public boolean toggle(UUID uuid) {
        boolean next = !isEnabledFor(uuid);
        autoSellPref.put(uuid, next);
        plugin.getDatabase().saveAutoSell(uuid, next);
        return next;
    }

    public void shutdown() {
        if (timer != null) timer.cancel();
        autoSellPref.clear();
    }
}
