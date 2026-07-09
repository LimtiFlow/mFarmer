package com.limitflow.mfarmer.salary;

import com.limitflow.mfarmer.MFarmer;
import com.limitflow.mfarmer.model.GroupData;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;

public final class SalaryService {

    private SalaryService() {}

    public static double calculate(MFarmer plugin, UUID uuid, GroupData group) {
        if (group == null) return 0;

        double mult = plugin.getBoostManager().getMultiplier(uuid)
                * plugin.getFarmEvent().getMultiplier()
                * plugin.getStreakManager().getBonusMultiplier(uuid);

        double total = 0;
        for (Map.Entry<Material, Integer> entry : plugin.getBackpackManager().getCropAmounts(uuid).entrySet()) {
            var crop = plugin.getConfigCache().getCropConfig(entry.getKey());
            double cropMult = crop != null ? crop.priceMultiplier() : 1.0;
            total += group.price() * entry.getValue() * cropMult * mult;
        }
        return Double.isFinite(total) && total >= 0 ? total : 0;
    }

    public static boolean pay(MFarmer plugin, Player player, boolean notify) {
        return payInternal(plugin, player, notify, "salary_success");
    }

    public static boolean payAuto(MFarmer plugin, Player player) {
        if (!plugin.getAutoSalaryManager().isEnabledFor(player.getUniqueId())) return false;
        return payInternal(plugin, player, true, "auto_salary_notify");
    }

    private static boolean payInternal(MFarmer plugin, Player player, boolean notify, String messageKey) {
        UUID uuid = player.getUniqueId();
        int amount = plugin.getBackpackManager().getAmount(uuid);
        if (amount <= 0) {
            if (notify) player.sendMessage(plugin.getConfigCache().getMessage("salary_fail"));
            return false;
        }

        GroupData group = plugin.getGroupManager().getGroup(player);
        if (group == null) return false;

        double total = calculate(plugin, uuid, group);
        plugin.getEconomyManager().deposit(player, total);
        plugin.getStatsManager().recordEarned(uuid, total);
        plugin.getQuestManager().onEarn(uuid, total);
        plugin.getBackpackManager().clear(uuid);

        if (plugin.getConfigCache().isStreakResetOnSalary()) {
            plugin.getStreakManager().reset(uuid);
        }

        if (notify) {
            String formatted = plugin.getConfigCache().formatMoney(total)
                    + " " + plugin.getConfigCache().getCurrencySymbol();
            player.sendMessage(plugin.getConfigCache().getMessage(messageKey)
                    .replace("{amount}", String.valueOf(amount))
                    .replace("{money}", formatted));
        }

        plugin.getMenu().refreshIfOpen(player);
        return true;
    }
}
