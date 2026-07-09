package com.limitflow.mfarmer.group;

import com.limitflow.mfarmer.MFarmer;
import com.limitflow.mfarmer.model.GroupData;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class GroupManager {

    private final MFarmer plugin;
    private final List<Map.Entry<String, GroupData>> sortedGroups;

    public GroupManager(MFarmer plugin) {
        this.plugin = plugin;
        this.sortedGroups = new ArrayList<>(plugin.getConfigCache().getGroups().entrySet());
        this.sortedGroups.sort((a, b) -> Double.compare(b.getValue().price(), a.getValue().price()));
    }

    public GroupData getGroup(Player player) {
        String id = getGroupId(player);
        if (id == null) return null;
        return plugin.getConfigCache().getGroups().get(id);
    }

    public String getGroupId(Player player) {
        for (Map.Entry<String, GroupData> entry : sortedGroups) {
            GroupData g = entry.getValue();
            if (g.permission().isEmpty() || player.hasPermission(g.permission())) {
                return entry.getKey();
            }
        }
        return null;
    }

    public String getGroupDisplayName(Player player) {
        GroupData group = getGroup(player);
        return group == null ? "—" : group.displayName();
    }

    public GroupData getGroupByUUID(UUID uuid) {
        Player player = Bukkit.getPlayer(uuid);
        if (player == null) return null;
        return getGroup(player);
    }
}
