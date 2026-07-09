package com.limitflow.mfarmer.streak;

import com.limitflow.mfarmer.MFarmer;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class StreakManager {

    private final MFarmer plugin;
    private final Map<UUID, StreakData> streaks = new ConcurrentHashMap<>();

    public StreakManager(MFarmer plugin) {
        this.plugin = plugin;
    }

    public void recordHarvest(UUID uuid) {
        if (!plugin.getConfigCache().isStreakEnabled()) return;

        long now = System.currentTimeMillis();
        long timeout = plugin.getConfigCache().getStreakTimeoutMs();

        streaks.compute(uuid, (id, data) -> {
            if (data == null || now - data.lastHit() > timeout) {
                return new StreakData(1, now);
            }
            return new StreakData(data.count() + 1, now);
        });
    }

    public void reset(UUID uuid) {
        streaks.remove(uuid);
    }

    public void unload(UUID uuid) {
        streaks.remove(uuid);
    }

    public int getStreak(UUID uuid) {
        StreakData data = streaks.get(uuid);
        if (data == null) return 0;
        if (System.currentTimeMillis() - data.lastHit() > plugin.getConfigCache().getStreakTimeoutMs()) {
            streaks.remove(uuid);
            return 0;
        }
        return data.count();
    }

    public double getBonusMultiplier(UUID uuid) {
        if (!plugin.getConfigCache().isStreakEnabled()) return 1.0;
        int streak = getStreak(uuid);
        if (streak < plugin.getConfigCache().getStreakThreshold()) return 1.0;
        return plugin.getConfigCache().getStreakBonusMultiplier();
    }

    public boolean isBonusActive(UUID uuid) {
        return getBonusMultiplier(uuid) > 1.0;
    }

    public void tickPlayer(Player player) {

        getStreak(player.getUniqueId());
    }

    private record StreakData(int count, long lastHit) {}
}
