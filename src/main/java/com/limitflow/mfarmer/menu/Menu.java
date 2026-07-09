package com.limitflow.mfarmer.menu;

import com.limitflow.mfarmer.MFarmer;
import com.limitflow.mfarmer.command.MenuCommand;
import com.limitflow.mfarmer.quest.QuestDef;
import com.limitflow.mfarmer.utils.Message;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.SimpleCommandMap;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.lang.reflect.Field;
import java.util.*;
import java.util.stream.Stream;

public class Menu {

    private final MFarmer plugin;
    private YamlConfiguration config;

    private final Map<String, MenuLayout> layouts = new HashMap<>();
    private final Map<String, Map<Integer, String>> menuActions = new HashMap<>();
    private final Map<UUID, String> openMenus = new HashMap<>();
    private final List<String> registeredCommands = new ArrayList<>();

    private String defaultMenuId = "stats";
    private boolean placeholderApiEnabled = false;
    private BukkitTask refreshTask;

    public Menu(MFarmer plugin) {
        this.plugin = plugin;
        placeholderApiEnabled = Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null;
        loadConfig();
    }

    public void loadConfig() {
        File file = new File(plugin.getDataFolder(), "menu.yml");
        if (!file.exists()) plugin.saveResource("menu.yml", false);
        config = YamlConfiguration.loadConfiguration(file);

        layouts.clear();
        menuActions.clear();

        var menusSection = config.getConfigurationSection("menus");
        if (menusSection == null) {
            loadLegacy();
            restartRefreshTask();
            return;
        }

        boolean first = true;
        for (String menuId : menusSection.getKeys(false)) {
            var sec = menusSection.getConfigurationSection(menuId);
            if (sec == null) continue;

            String title = Message.color(sec.getString("title", "Меню"));
            int size = sec.getInt("size", 27);
            List<ItemTemplate> items = new ArrayList<>();
            Map<Integer, String> actions = new HashMap<>();

            var itemsSec = sec.getConfigurationSection("items");
            if (itemsSec != null) {
                for (String key : itemsSec.getKeys(false)) {
                    var itemSec = itemsSec.getConfigurationSection(key);
                    if (itemSec == null) continue;
                    int slot = itemSec.getInt("slot");
                    items.add(new ItemTemplate(
                            slot,
                            itemSec.getString("material", "STONE"),
                            itemSec.getString("name", ""),
                            itemSec.getStringList("lore"),
                            itemSec.getString("action")
                    ));
                    if (itemSec.contains("action")) {
                        actions.put(slot, itemSec.getString("action"));
                    }
                }
            }

            layouts.put(menuId, new MenuLayout(title, size, items));
            menuActions.put(menuId, actions);

            if (first) {
                defaultMenuId = menuId;
                first = false;
            }

            String command = sec.getString("command");
            if (command != null && !command.isBlank()) {
                registerCommand(command.trim(), menuId);
            }
        }
        restartRefreshTask();
    }

    private void startRefreshTask() {
        int ticks = plugin.getConfigCache().getMenuRefreshTicks();
        refreshTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (openMenus.isEmpty()) return;
            for (UUID uuid : new ArrayList<>(openMenus.keySet())) {
                Player player = Bukkit.getPlayer(uuid);
                if (player == null || !player.isOnline()) {
                    openMenus.remove(uuid);
                    continue;
                }
                refreshIfOpen(player);
            }
        }, ticks, ticks);
    }

    private void restartRefreshTask() {
        if (refreshTask != null) refreshTask.cancel();
        if (plugin.getConfigCache() != null) startRefreshTask();
    }

    public void shutdown() {
        if (refreshTask != null) refreshTask.cancel();
        openMenus.clear();
    }

    private void registerCommand(String commandName, String menuId) {
        try {
            Field f = Bukkit.getServer().getClass().getDeclaredField("commandMap");
            f.setAccessible(true);
            SimpleCommandMap commandMap = (SimpleCommandMap) f.get(Bukkit.getServer());

            if (registeredCommands.contains(commandName)) {
                var known = commandMap.getCommand(commandName);
                if (known != null) known.unregister(commandMap);
            }

            commandMap.register(plugin.getName().toLowerCase(), new MenuCommand(plugin, commandName, menuId));
            registeredCommands.add(commandName);
        } catch (Exception e) {
            plugin.getLogger().warning("Не удалось зарегистрировать команду /" + commandName + ": " + e.getMessage());
        }
    }

    public void openMenu(Player player) {
        openMenu(player, defaultMenuId);
    }

    public void openMenu(Player player, String menuId) {
        MenuLayout layout = layouts.get(menuId);
        if (layout == null) {
            player.sendMessage(plugin.getConfigCache().getMessage("menu_not_found"));
            return;
        }

        MenuHolder holder = new MenuHolder(menuId);
        Inventory inv = Bukkit.createInventory(holder, layout.size(), layout.title());
        holder.setInventory(inv);

        fillInventory(player, layout, inv);
        openMenus.put(player.getUniqueId(), menuId);
        player.openInventory(inv);
    }

    public void refreshIfOpen(Player player) {
        if (!(player.getOpenInventory().getTopInventory().getHolder() instanceof MenuHolder holder)) {
            openMenus.remove(player.getUniqueId());
            return;
        }

        MenuLayout layout = layouts.get(holder.getId());
        if (layout == null) return;

        openMenus.put(player.getUniqueId(), holder.getId());
        fillInventory(player, layout, player.getOpenInventory().getTopInventory());
    }

    public void onClose(Player player) {
        openMenus.remove(player.getUniqueId());
    }

    private void fillInventory(Player player, MenuLayout layout, Inventory inv) {
        for (ItemTemplate tpl : layout.items()) {
            inv.setItem(tpl.slot(), buildItem(player, tpl));
        }
    }

    private static final String DAILY_QUESTS_MARKER = "%mfarmer_daily_quests_block%";

    private ItemStack buildItem(Player player, ItemTemplate tpl) {
        List<String> expandedLore = tpl.lore().stream()
                .flatMap(line -> line.equals(DAILY_QUESTS_MARKER)
                        ? buildDailyQuestLines(player).stream()
                        : Stream.of(line))
                .toList();
        List<String> resolvedLore = expandedLore.stream().map(l -> apply(player, l)).toList();
        String resolvedName = apply(player, tpl.name());
        String materialStr = tpl.material();

        if (materialStr.startsWith("HEAD:")) {
            return new ItemBuilder(Material.PLAYER_HEAD)
                    .name(resolvedName).lore(resolvedLore)
                    .customHead(materialStr.substring(5).trim())
                    .build();
        }
        if (materialStr.equalsIgnoreCase("PLAYER_HEAD")) {
            return new ItemBuilder(Material.PLAYER_HEAD)
                    .name(resolvedName).lore(resolvedLore)
                    .playerHead(player)
                    .build();
        }
        Material material;
        try {
            material = Material.valueOf(materialStr.toUpperCase());
        } catch (IllegalArgumentException e) {
            material = Material.STONE;
        }
        return new ItemBuilder(material).name(resolvedName).lore(resolvedLore).build();
    }

    private List<String> buildDailyQuestLines(Player player) {
        UUID uuid = player.getUniqueId();
        List<QuestDef> active = plugin.getQuestManager().getActiveDailyQuests();
        if (active.isEmpty()) {
            return List.of(" &7Квестов на сегодня нет");
        }
        List<String> lines = new ArrayList<>(active.size());
        for (QuestDef quest : active) {
            int progress = plugin.getQuestManager().getProgress(uuid, quest);
            boolean done = plugin.getQuestManager().isCompleted(uuid, quest);
            lines.add(" &7" + questLabel(quest) + ": &f" + progress + "&7/&f" + quest.target()
                    + (done ? " &a✔" : ""));
        }
        return lines;
    }

    private String questLabel(QuestDef quest) {
        return switch (quest.type()) {
            case HARVEST -> {
                Material material = quest.crop() == null ? null : plugin.getConfigCache().findCropByKey(quest.crop());
                var cropConfig = material == null ? null : plugin.getConfigCache().getCrops().get(material);
                yield cropConfig != null ? cropConfig.displayName() : String.valueOf(quest.crop());
            }
            case HARVEST_ANY -> "Любой урожай";
            case EARN -> "Заработок";
        };
    }

    public String getAction(String menuId, int slot) {
        Map<Integer, String> actions = menuActions.get(menuId);
        return actions == null ? null : actions.get(slot);
    }

    public String getDefaultMenuId() { return defaultMenuId; }

    private void loadLegacy() {
        String title = Message.color(config.getString("menu.title", "Статистика"));
        int size = config.getInt("menu.size", 27);
        layouts.put("stats", new MenuLayout(title, size, List.of()));
        menuActions.put("stats", new HashMap<>());
        defaultMenuId = "stats";
    }

    private String apply(Player player, String text) {
        String colored = Message.color(text);
        colored = resolveInternal(player, colored);
        if (placeholderApiEnabled) {
            return me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(player, colored);
        }
        return colored;
    }

    private String resolveInternal(Player player, String text) {
        if (player == null) return text;
        var plugin = MFarmer.getInstance();
        UUID uuid = player.getUniqueId();
        int amount = plugin.getBackpackManager().getAmount(uuid);
        int capacity = plugin.getBackpackManager().getTotalCapacity(uuid);
        int bonus = plugin.getBackpackManager().getExtraCapacity(uuid);
        double mult = plugin.getBoostManager().getMultiplier(uuid) * plugin.getFarmEvent().getMultiplier();
        int streak = plugin.getStreakManager().getStreak(uuid);
        var group = plugin.getGroupManager().getGroup(player);
        double salary = com.limitflow.mfarmer.salary.SalaryService.calculate(plugin, uuid, group);

        text = text.replace("%mfarmer_name%", player.getName())
                .replace("%mfarmer_amount%", String.valueOf(amount))
                .replace("%mfarmer_capacity%", String.valueOf(capacity))
                .replace("%mfarmer_bonus_slots%", String.valueOf(bonus))
                .replace("%mfarmer_multiplier%", String.format("%.1fx", mult))
                .replace("%mfarmer_group%", plugin.getGroupManager().getGroupDisplayName(player))
                .replace("%mfarmer_streak%", String.valueOf(streak))
                .replace("%mfarmer_streak_bonus%", plugin.getStreakManager().isBonusActive(uuid) ? "Да" : "Нет")
                .replace("%mfarmer_auto_sell%", plugin.getAutoSalaryManager().isEnabledFor(uuid)
                        ? plugin.getConfigCache().getMessage("auto_sell_state_on", "&aВКЛ")
                        : plugin.getConfigCache().getMessage("auto_sell_state_off", "&7ВЫКЛ"))
                .replace("%mfarmer_boost_time%", plugin.getBoostManager().getGlobalRemainingTime())
                .replace("%mfarmer_local_boost_time%", plugin.getBoostManager().getLocalRemainingTime(uuid))
                .replace("%mfarmer_salary%", plugin.getConfigCache().formatMoney(salary)
                        + " " + plugin.getConfigCache().getCurrencySymbol());

        for (Map.Entry<Material, com.limitflow.mfarmer.config.CropConfig> crop
                : plugin.getConfigCache().getCrops().entrySet()) {
            String key = plugin.getConfigCache().getCropKey(crop.getKey());
            if (key == null) continue;
            int bag = plugin.getBackpackManager().getCropAmounts(uuid).getOrDefault(crop.getKey(), 0);
            long stat = plugin.getStatsManager().getHarvested(uuid, key);
            text = text.replace("%mfarmer_crop_" + key + "%", String.valueOf(bag))
                    .replace("%mfarmer_stat_" + key + "%", String.valueOf(stat));
        }

        for (var quest : plugin.getConfigCache().getQuests()) {
            int prog = plugin.getQuestManager().getProgress(uuid, quest);
            String done = plugin.getQuestManager().isCompleted(uuid, quest) ? "✔" : "";
            text = text.replace("%mfarmer_quest_" + quest.id() + "_progress%", String.valueOf(prog))
                    .replace("%mfarmer_quest_" + quest.id() + "_target%", String.valueOf(quest.target()))
                    .replace("%mfarmer_quest_" + quest.id() + "_done%", done);
        }

        return text;
    }

    private record MenuLayout(String title, int size, List<ItemTemplate> items) {}
    private record ItemTemplate(int slot, String material, String name, List<String> lore, String action) {}
}
