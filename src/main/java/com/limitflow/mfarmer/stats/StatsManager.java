package com.limitflow.mfarmer.stats;

import com.limitflow.mfarmer.MFarmer;
import org.bukkit.Bukkit;
import org.bukkit.Material;

import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class StatsManager {

    private final MFarmer plugin;

    private final Map<UUID, Map<String, Long>> cache = new ConcurrentHashMap<>();
    private final Map<UUID, Double> earnedPending = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, Integer>> harvestPending = new ConcurrentHashMap<>();

    public StatsManager(MFarmer plugin) {
        this.plugin = plugin;
        Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::flush, 600L, 600L);
    }

    public void preload(UUID uuid) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            Map<String, Long> stats = plugin.getDatabase().loadCropStats(uuid);
            if (!stats.isEmpty()) {
                cache.merge(uuid, new ConcurrentHashMap<>(stats), (a, b) -> {
                    b.forEach((k, v) -> a.merge(k, v, Long::sum));
                    return a;
                });
            }
        });
    }

    public void unload(UUID uuid) {
        flushPlayer(uuid);
        cache.remove(uuid);
    }

    public void recordHarvest(UUID uuid, Material material, int amount) {
        String key = plugin.getConfigCache().getCropKey(material);
        if (key == null) return;

        cache.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>())
                .merge(key, (long) amount, Long::sum);

        harvestPending.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>())
                .merge(key, amount, Integer::sum);
    }

    public void recordEarned(UUID uuid, double amount) {
        if (amount <= 0) return;
        earnedPending.merge(uuid, amount, Double::sum);
    }

    public long getHarvested(UUID uuid, String cropKey) {
        Map<String, Long> stats = cache.get(uuid);
        return stats == null ? 0 : stats.getOrDefault(cropKey, 0L);
    }

    public Map<String, Long> getAll(UUID uuid) {
        Map<String, Long> stats = cache.get(uuid);
        return stats == null ? Map.of() : Collections.unmodifiableMap(stats);
    }

    public void flush() {
        if (harvestPending.isEmpty() && earnedPending.isEmpty()) return;

        Map<UUID, Map<String, Integer>> harvestBatch = Map.copyOf(harvestPending);
        harvestPending.clear();
        if (!harvestBatch.isEmpty()) {
            plugin.getDatabase().addHarvestBatch(harvestBatch);
        }

        Map<UUID, Double> earnBatch = Map.copyOf(earnedPending);
        earnedPending.clear();
        if (!earnBatch.isEmpty()) {
            plugin.getDatabase().addEarnedBatch(earnBatch);
        }
    }

    private void flushPlayer(UUID uuid) {
        Map<String, Integer> h = harvestPending.remove(uuid);
        if (h != null && !h.isEmpty()) {
            plugin.getDatabase().addHarvestBatch(Map.of(uuid, h));
        }
        Double e = earnedPending.remove(uuid);
        if (e != null && e > 0) {
            plugin.getDatabase().addEarnedBatch(Map.of(uuid, e));
        }
    }

    public void shutdown() {
        flush();
    }
}
