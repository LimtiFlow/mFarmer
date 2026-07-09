package com.limitflow.mfarmer.utils;

import com.limitflow.mfarmer.MFarmer;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

public final class Fx {

    private Fx() {}

    public static void questComplete(MFarmer plugin, Player player) {
        if (!plugin.getConfigCache().isQuestFxEnabled()) return;

        Sound sound;
        try {
            sound = Sound.valueOf(plugin.getConfigCache().getQuestSound().toUpperCase());
        } catch (IllegalArgumentException e) {
            sound = Sound.ENTITY_PLAYER_LEVELUP;
        }
        player.playSound(player.getLocation(), sound,
                plugin.getConfigCache().getQuestSoundVolume(),
                plugin.getConfigCache().getQuestSoundPitch());

        Particle particle;
        try {
            particle = Particle.valueOf(plugin.getConfigCache().getQuestParticle().toUpperCase());
        } catch (IllegalArgumentException e) {
            particle = Particle.TOTEM;
        }
        player.getWorld().spawnParticle(
                particle,
                player.getLocation().add(0, 1, 0),
                plugin.getConfigCache().getQuestParticleCount(),
                0.4, 0.5, 0.4
        );
    }
}
