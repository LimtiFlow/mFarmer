package com.limitflow.mfarmer.quest;

import com.limitflow.mfarmer.MFarmer;
import com.limitflow.mfarmer.utils.Fx;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.time.LocalDate;
import java.time.temporal.WeekFields;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public class QuestManager {

    private final MFarmer plugin;

    private final Map<UUID, Map<String, QuestProgress>> cache = new ConcurrentHashMap<>();
    private final Set<String> dirty = ConcurrentHashMap.newKeySet();

    private volatile long cachedPoolDay = Long.MIN_VALUE;
    private volatile Set<String> cachedActiveDailyIds = Set.of();

    public QuestManager(MFarmer plugin) {
        this.plugin = plugin;
        Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::flushDirty, 400L, 400L);
    }

    public void preload(UUID uuid) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<QuestProgress> rows = plugin.getDatabase().loadQuestProgress(uuid);
            if (rows.isEmpty()) return;
            Map<String, QuestProgress> map = cache.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>());
            for (QuestProgress row : rows) {
                map.put(row.questId(), row);
            }
        });
    }

    public void unload(UUID uuid) {
        flushPlayer(uuid);
        cache.remove(uuid);
    }

    public void onHarvest(UUID uuid, Material material, int amount) {
        String cropKey = plugin.getConfigCache().getCropKey(material);
        if (cropKey == null) return;

        Player player = Bukkit.getPlayer(uuid);
        for (QuestDef quest : plugin.getConfigCache().getQuests()) {
            if (!isActiveToday(quest)) continue;
            if (quest.type() == QuestDef.QuestType.HARVEST) {
                if (quest.crop() == null || !quest.crop().equalsIgnoreCase(cropKey)) continue;
            } else if (quest.type() != QuestDef.QuestType.HARVEST_ANY) {
                continue;
            }
            addProgress(uuid, player, quest, amount);
        }
    }

    public void onEarn(UUID uuid, double amount) {
        if (amount <= 0) return;
        Player player = Bukkit.getPlayer(uuid);
        int add = (int) Math.floor(amount);
        if (add <= 0) return;

        for (QuestDef quest : plugin.getConfigCache().getQuests()) {
            if (!isActiveToday(quest)) continue;
            if (quest.type() != QuestDef.QuestType.EARN) continue;
            addProgress(uuid, player, quest, add);
        }
    }

    public boolean isActiveToday(QuestDef quest) {
        if (quest.period() != QuestDef.QuestPeriod.DAILY) return true;
        return getActiveDailyIds().contains(quest.id());
    }

    public List<QuestDef> getActiveDailyQuests() {
        Set<String> activeIds = getActiveDailyIds();
        return plugin.getConfigCache().getQuests().stream()
                .filter(q -> q.period() == QuestDef.QuestPeriod.DAILY && activeIds.contains(q.id()))
                .toList();
    }

    private Set<String> getActiveDailyIds() {
        long today = LocalDate.now().toEpochDay();
        if (today != cachedPoolDay) {
            recomputeDailyPool(today);
        }
        return cachedActiveDailyIds;
    }

    public void invalidateDailyPool() {
        cachedPoolDay = Long.MIN_VALUE;
    }

    private synchronized void recomputeDailyPool(long today) {
        if (today == cachedPoolDay) return;
        List<QuestDef> dailyPool = plugin.getConfigCache().getQuests().stream()
                .filter(q -> q.period() == QuestDef.QuestPeriod.DAILY)
                .sorted(Comparator.comparing(QuestDef::id))
                .toList();

        int poolSize = plugin.getConfigCache().getDailyPoolSize();
        Set<String> active;
        if (poolSize <= 0 || poolSize >= dailyPool.size()) {

            active = dailyPool.stream().map(QuestDef::id).collect(Collectors.toSet());
        } else {
            List<QuestDef> shuffled = new ArrayList<>(dailyPool);
            long drawSeed = plugin.getConfigCache().getDailySeed() * 1_000_003L + today;
            Collections.shuffle(shuffled, new Random(drawSeed));
            active = shuffled.stream().limit(poolSize).map(QuestDef::id).collect(Collectors.toSet());
        }

        cachedActiveDailyIds = active;
        cachedPoolDay = today;
    }

    public int getProgress(UUID uuid, QuestDef quest) {
        QuestProgress row = getRow(uuid, quest);
        return row == null ? 0 : row.progress();
    }

    public boolean isCompleted(UUID uuid, QuestDef quest) {
        QuestProgress row = getRow(uuid, quest);
        return row != null && row.completed();
    }

    public QuestProgress getRow(UUID uuid, QuestDef quest) {
        Map<String, QuestProgress> map = cache.get(uuid);
        if (map == null) return null;
        QuestProgress row = map.get(quest.id());
        if (row == null || !row.periodKey().equals(periodKey(quest.period()))) return null;
        return row;
    }

    public Optional<QuestDef> findQuest(String id) {
        return plugin.getConfigCache().getQuests().stream()
                .filter(q -> q.id().equalsIgnoreCase(id))
                .findFirst();
    }

    private void addProgress(UUID uuid, Player player, QuestDef quest, int amount) {
        String period = periodKey(quest.period());
        Map<String, QuestProgress> map = cache.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>());

        QuestProgress current = map.get(quest.id());
        if (current != null && !current.periodKey().equals(period)) {
            current = null;
        }

        if (current != null && current.completed()) return;

        int progress = (current == null ? 0 : current.progress()) + amount;
        boolean done = progress >= quest.target();
        if (done) progress = quest.target();

        QuestProgress updated = new QuestProgress(quest.id(), period, progress, done);
        map.put(quest.id(), updated);
        dirty.add(uuid + ":" + quest.id());

        if (done && player != null) {
            complete(player, quest);
        } else if (player != null) {
            plugin.getMenu().refreshIfOpen(player);
        }
    }

    private void complete(Player player, QuestDef quest) {
        String msg = plugin.getConfigCache().getMessage("quest_complete")
                .replace("{quest}", quest.id())
                .replace("{target}", String.valueOf(quest.target()));
        player.sendMessage(msg);
        Fx.questComplete(plugin, player);

        for (String cmd : quest.rewardCommands()) {
            String run = cmd.replace("{player}", player.getName())
                    .replace("{quest}", quest.id());
            Bukkit.getScheduler().runTask(plugin, () ->
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), run));
        }
        plugin.getMenu().refreshIfOpen(player);
    }

    private String periodKey(QuestDef.QuestPeriod period) {
        LocalDate now = LocalDate.now();
        if (period == QuestDef.QuestPeriod.DAILY) {
            return "d:" + now;
        }
        WeekFields wf = WeekFields.ISO;
        return "w:" + now.get(wf.weekBasedYear()) + "-" + now.get(wf.weekOfWeekBasedYear());
    }

    private void flushDirty() {
        if (dirty.isEmpty()) return;
        Iterator<String> it = dirty.iterator();
        while (it.hasNext()) {
            String token = it.next();
            it.remove();
            int sep = token.indexOf(':');
            if (sep < 0) continue;
            UUID uuid = UUID.fromString(token.substring(0, sep));
            String questId = token.substring(sep + 1);
            Map<String, QuestProgress> map = cache.get(uuid);
            if (map == null) continue;
            QuestProgress row = map.get(questId);
            if (row == null) continue;
            plugin.getDatabase().saveQuestProgress(uuid, row);
        }
    }

    private void flushPlayer(UUID uuid) {
        Map<String, QuestProgress> map = cache.get(uuid);
        if (map == null) return;
        for (QuestProgress row : map.values()) {
            plugin.getDatabase().saveQuestProgress(uuid, row);
        }
    }

    public void shutdown() {
        flushDirty();
        for (UUID uuid : cache.keySet()) flushPlayer(uuid);
    }

    public record QuestProgress(String questId, String periodKey, int progress, boolean completed) {}
}
