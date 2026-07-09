package com.limitflow.mfarmer.menu;

import com.limitflow.mfarmer.MFarmer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;

public class MenuListener implements Listener {

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof MenuHolder holder)) return;

        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player player)) return;

        String action = MFarmer.getInstance().getMenu().getAction(holder.getId(), e.getRawSlot());
        if (action == null) return;

        handleAction(player, action);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (e.getInventory().getHolder() instanceof MenuHolder) {
            MFarmer.getInstance().getMenu().onClose((Player) e.getPlayer());
        }
    }

    private void handleAction(Player player, String action) {
        MFarmer plugin = MFarmer.getInstance();

        switch (action) {
            case "salary" -> {
                player.performCommand("mfarmer salary");
                Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.getMenu().refreshIfOpen(player), 1L);
                return;
            }
            case "auto" -> {
                player.performCommand("mfarmer auto");
                Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.getMenu().refreshIfOpen(player), 1L);
                return;
            }
            case "upgrade" -> {
                player.performCommand("mfarmer upgrade");
                Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.getMenu().refreshIfOpen(player), 1L);
                return;
            }
            case "top" -> {
                player.performCommand("mfarmer top");
                return;
            }
        }

        if (action.startsWith("cmd:")) {
            String cmd = action.substring(4).trim().replace("{player}", player.getName());
            player.performCommand(cmd);
            return;
        }

        if (action.startsWith("console:")) {
            String cmd = action.substring(8).trim().replace("{player}", player.getName());
            Bukkit.getScheduler().runTask(plugin, () ->
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd));
            return;
        }

        if (action.startsWith("menu:")) {
            plugin.getMenu().openMenu(player, action.substring(5).trim());
            return;
        }

        player.performCommand(action);
    }
}
