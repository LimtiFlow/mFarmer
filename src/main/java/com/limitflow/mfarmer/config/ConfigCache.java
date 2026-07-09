package com.limitflow.mfarmer.config;

import com.limitflow.mfarmer.model.GroupData;
import com.limitflow.mfarmer.quest.QuestDef;
import com.limitflow.mfarmer.utils.Message;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.*;

public class ConfigCache {

    private final Map<String, GroupData> groups = new LinkedHashMap<>();
    private final Map<String, String> messages = new HashMap<>();
    private final Map<String, List<String>> messageLists = new HashMap<>();
    private final Map<Material, CropConfig> crops = new HashMap<>();
    private final Map<Material, String> cropKeys = new HashMap<>();
    private final List<QuestDef> quests = new ArrayList<>();
    private int dailyPoolSize = 0;
    private long dailySeed = 0L;

    private long restoreDelay = 20L;
    private List<String> regions = new ArrayList<>();

    private Set<String> regionsLower = Collections.emptySet();
    private String soundType = "ENTITY_ITEM_PICKUP";
    private float soundVolume = 1f;
    private float soundPitch = 1f;

    private boolean restoreFxEnabled = true;
    private String restoreParticle = "VILLAGER_HAPPY";
    private int restoreParticleCount = 6;
    private String restoreSound = "BLOCK_CROP_BREAK";
    private float restoreSoundVolume = 0.6f;
    private float restoreSoundPitch = 1.1f;

    private boolean questFxEnabled = true;
    private String questParticle = "TOTEM";
    private int questParticleCount = 25;
    private String questSound = "ENTITY_PLAYER_LEVELUP";
    private float questSoundVolume = 1.0f;
    private float questSoundPitch = 1.0f;

    private double upgradeBaseCost = 1000.0;
    private double upgradeCostPerSlot = 10.0;
    private int upgradeSlotsPerLevel = 10;
    private int maxExtraCapacity = 0;

    private String currencyProvider = "playerpoints";
    private String currencySymbol = "₽";

    private double eventMultiplier = 2.0;
    private int eventDurationMinutes = 30;
    private List<String> eventScheduleTimes = new ArrayList<>();
    private String eventWinnerCommands = "";

    private boolean streakEnabled = true;
    private long streakTimeoutMs = 3000;
    private int streakThreshold = 50;
    private double streakBonusMultiplier = 1.1;
    private boolean streakResetOnSalary = true;

    private boolean autoSalaryOnFull = false;
    private int autoSalaryInterval = 0;

    private int menuRefreshTicks = 10;

    private DecimalFormat cachedFormat;

    public void load(@NotNull FileConfiguration config) {
        groups.clear();
        crops.clear();
        cropKeys.clear();
        quests.clear();

        ConfigurationSection groupsSection = config.getConfigurationSection("groups");
        if (groupsSection != null) {
            for (String key : groupsSection.getKeys(false)) {
                String perm = config.getString("groups." + key + ".permission", "");
                double price = config.getDouble("groups." + key + ".price", 1.0);
                int capacity = config.getInt("groups." + key + ".capacity", 64);
                String display = config.getString("groups." + key + ".displayName", key);
                groups.put(key, new GroupData(perm, price, capacity, display));
            }
        }

        restoreDelay = config.getLong("settings.restoreDelay", 20L);

        if (config.isList("settings.regions")) {
            regions = config.getStringList("settings.regions");
        } else {
            String single = config.getString("settings.region", "farmer_zone");
            regions = new ArrayList<>(List.of(single));
        }
        Set<String> lower = new HashSet<>(regions.size());
        for (String name : regions) lower.add(name.toLowerCase(Locale.ROOT));
        regionsLower = Collections.unmodifiableSet(lower);

        soundType   = config.getString("settings.sound.type", "ENTITY_ITEM_PICKUP");
        soundVolume = (float) config.getDouble("settings.sound.volume", 1.0);
        soundPitch  = (float) config.getDouble("settings.sound.pitch", 1.0);

        restoreFxEnabled = config.getBoolean("settings.restoreFx.enabled", true);
        restoreParticle = config.getString("settings.restoreFx.particle", "VILLAGER_HAPPY");
        restoreParticleCount = config.getInt("settings.restoreFx.particleCount", 6);
        restoreSound = config.getString("settings.restoreFx.sound", "BLOCK_CROP_BREAK");
        restoreSoundVolume = (float) config.getDouble("settings.restoreFx.soundVolume", 0.6);
        restoreSoundPitch = (float) config.getDouble("settings.restoreFx.soundPitch", 1.1);

        questFxEnabled = config.getBoolean("settings.questCompleteFx.enabled", true);
        questParticle = config.getString("settings.questCompleteFx.particle", "TOTEM");
        questParticleCount = config.getInt("settings.questCompleteFx.particleCount", 25);
        questSound = config.getString("settings.questCompleteFx.sound", "ENTITY_PLAYER_LEVELUP");
        questSoundVolume = (float) config.getDouble("settings.questCompleteFx.soundVolume", 1.0);
        questSoundPitch = (float) config.getDouble("settings.questCompleteFx.soundPitch", 1.0);

        upgradeBaseCost      = config.getDouble("upgrade.baseCost", 1000.0);
        upgradeCostPerSlot   = config.getDouble("upgrade.costPerSlot", 10.0);
        upgradeSlotsPerLevel = config.getInt("upgrade.slotsPerLevel", 10);
        maxExtraCapacity     = config.getInt("upgrade.maxExtraCapacity", 0);

        currencyProvider = config.getString("currency.provider", "playerpoints").toLowerCase();
        currencySymbol   = config.getString("currency.symbol", "₽");

        String currencyFormat = config.getString("currency.format", "#,##0.00");
        String dec = config.getString("currency.decimalSeparator", ",");
        String grp = config.getString("currency.groupingSeparator", " ");
        char decSep = dec.isEmpty() ? ',' : dec.charAt(0);
        char grpSep = grp.isEmpty() ? ' ' : grp.charAt(0);
        try {
            DecimalFormatSymbols symbols = new DecimalFormatSymbols();
            symbols.setDecimalSeparator(decSep);
            symbols.setGroupingSeparator(grpSep);
            cachedFormat = new DecimalFormat(currencyFormat, symbols);
        } catch (Exception e) {
            cachedFormat = new DecimalFormat("#,##0.00");
        }

        eventMultiplier      = config.getDouble("event.multiplier", 2.0);
        eventDurationMinutes = config.getInt("event.duration-minutes", 30);
        eventScheduleTimes   = config.getStringList("event.schedule");
        eventWinnerCommands  = config.getString("event.winner-commands", "");

        streakEnabled = config.getBoolean("streak.enabled", true);
        streakTimeoutMs = config.getLong("streak.timeoutSeconds", 3) * 1000L;
        streakThreshold = config.getInt("streak.threshold", 50);
        streakBonusMultiplier = config.getDouble("streak.bonusMultiplier", 1.1);
        streakResetOnSalary = config.getBoolean("streak.resetOnSalary", true);

        autoSalaryOnFull = config.getBoolean("auto-salary.onFull", false);
        autoSalaryInterval = config.getInt("auto-salary.intervalSeconds", 0);

        menuRefreshTicks = Math.max(5, config.getInt("menu.refreshTicks", 10));

        loadCrops(config);
        loadQuests(config);
    }

    private void loadCrops(FileConfiguration config) {
        ConfigurationSection cropsSection = config.getConfigurationSection("crops");
        if (cropsSection != null) {
            for (String key : cropsSection.getKeys(false)) {
                String matName = config.getString("crops." + key + ".material", key.toUpperCase());
                double mult    = config.getDouble("crops." + key + ".priceMultiplier", 1.0);
                String display = config.getString("crops." + key + ".displayName", key);
                try {
                    Material mat = Material.valueOf(matName.toUpperCase());
                    crops.put(mat, new CropConfig(mat, mult, display));
                    cropKeys.put(mat, key);
                } catch (IllegalArgumentException ignored) {}
            }
        }
        if (crops.isEmpty()) {
            crops.put(Material.WHEAT, new CropConfig(Material.WHEAT, 1.0, "Пшеница"));
            cropKeys.put(Material.WHEAT, "wheat");
        }
    }

    private void loadQuests(FileConfiguration config) {
        quests.clear();
        ConfigurationSection root = config.getConfigurationSection("quests");
        if (root == null) return;

        dailyPoolSize = root.getInt("daily-pool-size", 0);
        dailySeed = root.getLong("seed", 0L);

        loadQuestSection(root.getConfigurationSection("daily"), QuestDef.QuestPeriod.DAILY);
        loadQuestSection(root.getConfigurationSection("weekly"), QuestDef.QuestPeriod.WEEKLY);
    }

    private void loadQuestSection(ConfigurationSection section, QuestDef.QuestPeriod period) {
        if (section == null) return;
        for (String id : section.getKeys(false)) {
            ConfigurationSection q = section.getConfigurationSection(id);
            if (q == null) continue;

            String typeStr = q.getString("type", "harvest").toLowerCase();
            QuestDef.QuestType type = switch (typeStr) {
                case "earn" -> QuestDef.QuestType.EARN;
                case "harvest_any", "any" -> QuestDef.QuestType.HARVEST_ANY;
                default -> QuestDef.QuestType.HARVEST;
            };
            String crop = q.getString("crop");
            int target = q.getInt("amount", q.getInt("target", 100));
            List<String> rewards = q.getStringList("reward-commands");
            if (rewards.isEmpty()) {
                String single = q.getString("reward-commands", "");
                if (!single.isBlank()) rewards = List.of(single.split(";"));
            }
            quests.add(new QuestDef(id, period, type, crop, target, rewards));
        }
    }

    public void loadMessages(@NotNull FileConfiguration msgConfig) {
        messages.clear();
        messageLists.clear();

        ConfigurationSection msgSection = msgConfig.getConfigurationSection("messages");
        if (msgSection == null) return;

        for (String key : msgSection.getKeys(false)) {
            if (msgSection.isList(key)) {
                List<String> list = msgSection.getStringList(key);
                list.replaceAll(Message::color);
                messageLists.put(key, list);
            } else {
                messages.put(key, Message.color(msgSection.getString(key, "")));
            }
        }
    }

    public String formatMoney(double value) {
        if (cachedFormat == null) return String.format("%.2f", value);
        return cachedFormat.format(value);
    }

    @Nullable
    public CropConfig getCropConfig(Material material) { return crops.get(material); }

    @Nullable
    public String getCropKey(Material material) { return cropKeys.get(material); }

    @Nullable
    public Material findCropByKey(String key) {
        for (Map.Entry<Material, String> entry : cropKeys.entrySet()) {
            if (entry.getValue().equalsIgnoreCase(key)) return entry.getKey();
        }
        return null;
    }

    public Map<Material, CropConfig> getCrops()        { return Collections.unmodifiableMap(crops); }
    public Map<String, GroupData> getGroups()          { return groups; }
    public List<QuestDef> getQuests()                  { return Collections.unmodifiableList(quests); }
    public int getDailyPoolSize()                       { return dailyPoolSize; }
    public long getDailySeed()                           { return dailySeed; }

    public long getRestoreDelay()                      { return restoreDelay; }
    public List<String> getRegions()                   { return regions; }
    public Set<String> getRegionsLower()                { return regionsLower; }
    public String getSoundType()                       { return soundType; }
    public float getSoundVolume()                      { return soundVolume; }
    public float getSoundPitch()                       { return soundPitch; }

    public boolean isRestoreFxEnabled()                { return restoreFxEnabled; }
    public String getRestoreParticle()                 { return restoreParticle; }
    public int getRestoreParticleCount()               { return restoreParticleCount; }
    public String getRestoreSound()                    { return restoreSound; }
    public float getRestoreSoundVolume()               { return restoreSoundVolume; }
    public float getRestoreSoundPitch()                { return restoreSoundPitch; }

    public boolean isQuestFxEnabled()                  { return questFxEnabled; }
    public String getQuestParticle()                   { return questParticle; }
    public int getQuestParticleCount()                  { return questParticleCount; }
    public String getQuestSound()                      { return questSound; }
    public float getQuestSoundVolume()                  { return questSoundVolume; }
    public float getQuestSoundPitch()                   { return questSoundPitch; }

    public double getUpgradeBaseCost()                 { return upgradeBaseCost; }
    public double getUpgradeCostPerSlot()              { return upgradeCostPerSlot; }
    public int getUpgradeSlotsPerLevel()               { return upgradeSlotsPerLevel; }
    public int getMaxExtraCapacity()                   { return maxExtraCapacity; }
    public String getCurrencySymbol()                  { return currencySymbol; }
    public String getCurrencyProvider()                { return currencyProvider; }
    public double getEventMultiplier()                 { return eventMultiplier; }
    public int getEventDurationMinutes()               { return eventDurationMinutes; }
    public List<String> getEventScheduleTimes()        { return eventScheduleTimes; }
    public String getEventWinnerCommands()             { return eventWinnerCommands; }

    public boolean isStreakEnabled()                   { return streakEnabled; }
    public long getStreakTimeoutMs()                   { return streakTimeoutMs; }
    public int getStreakThreshold()                    { return streakThreshold; }
    public double getStreakBonusMultiplier()           { return streakBonusMultiplier; }
    public boolean isStreakResetOnSalary()             { return streakResetOnSalary; }

    public boolean isAutoSalaryOnFull()                { return autoSalaryOnFull; }
    public int getAutoSalaryInterval()                 { return autoSalaryInterval; }
    public int getMenuRefreshTicks()                   { return menuRefreshTicks; }

    public List<String> getMessageList(String key) {
        return messageLists.getOrDefault(key, List.of());
    }

    public String getMessage(String key) {
        return messages.getOrDefault(key, "§cНет текста: " + key);
    }

    public String getMessage(String key, String def) {
        return messages.getOrDefault(key, Message.color(def));
    }
}
