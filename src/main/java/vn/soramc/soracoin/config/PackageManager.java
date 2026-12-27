package vn.soramc.soracoin.config;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import vn.soramc.soracoin.SoraCoinPlugin;
import vn.soramc.soracoin.model.FlashOfferTemplate;
import vn.soramc.soracoin.model.PromoDealPackage;
import vn.soramc.soracoin.model.TopUpPackage;
import vn.soramc.soracoin.util.TimeUtil;

import java.io.File;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

public final class PackageManager {
    private final SoraCoinPlugin plugin;
    private final ConfigManager configManager;
    private volatile Map<String, TopUpPackage> topUpPackages = Collections.emptyMap();
    private volatile Map<String, FlashOfferTemplate> flashOffers = Collections.emptyMap();
    private volatile Map<String, PromoDealPackage> promoDeals = Collections.emptyMap();

    public PackageManager(SoraCoinPlugin plugin, ConfigManager configManager) {
        this.plugin = plugin;
        this.configManager = configManager;
        reload();
    }

    public void reload() {
        File file = new File(plugin.getDataFolder(), "packages.yml");
        if (!file.exists()) {
            plugin.saveResource("packages.yml", false);
        }
        FileConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ZoneId zone = configManager.zoneId();

        Map<String, TopUpPackage> loadedTopUps = new LinkedHashMap<>();
        Set<Integer> usedTopUpSlots = new HashSet<>();
        ConfigurationSection topSec = yaml.getConfigurationSection("topup-packages");
        if (topSec != null) {
            for (String key : topSec.getKeys(false)) {
                ConfigurationSection sec = topSec.getConfigurationSection(key);
                if (sec == null) {
                    continue;
                }
                int rawSlot = sec.getInt("slot", -1);
                if (rawSlot < 0 || rawSlot >= 27 || rawSlot == 22) {
                    plugin.getLogger().warning("packages.yml: topup-packages." + key + " has invalid/reserved slot " + rawSlot + " (skipping; slot 22 is reserved for Back button).");
                    continue;
                }
                if (!usedTopUpSlots.add(rawSlot)) {
                    plugin.getLogger().warning("packages.yml: topup-packages." + key + " duplicates slot " + rawSlot + " (skipping).");
                    continue;
                }
                Material mat = parseMaterial(sec.getString("material", "GOLD_INGOT"), Material.GOLD_INGOT);
                String name = sec.getString("name", "&6" + key);
                long priceVnd = Math.max(0L, sec.getLong("price-vnd", 0L));
                long instantCoins = Math.max(0L, sec.getLong("instant-coins", 0L));
                List<Long> dailyCoins = new ArrayList<>();
                for (Long v : sec.getLongList("daily-coins")) {
                    if (v != null && v > 0L) {
                        dailyCoins.add(v);
                    }
                }
                List<String> lore = sec.getStringList("lore");
                String cmd = sec.getString("player-command", "");
                List<String> chatLines = sec.getStringList("chat-lines");
                loadedTopUps.put(key, new TopUpPackage(
                        key, rawSlot, mat, name, priceVnd, instantCoins, List.copyOf(dailyCoins),
                        List.copyOf(lore), cmd, List.copyOf(chatLines)
                ));
            }
        }

        Map<String, FlashOfferTemplate> loadedOffers = new LinkedHashMap<>();
        ConfigurationSection offerSec = yaml.getConfigurationSection("flash-offers");
        if (offerSec != null) {
            for (String key : offerSec.getKeys(false)) {
                ConfigurationSection sec = offerSec.getConfigurationSection(key);
                if (sec == null) {
                    continue;
                }
                Material mat = parseMaterial(sec.getString("material", "EMERALD"), Material.EMERALD);
                String name = sec.getString("name", "&e&lƯU ĐÃI RIÊNG");
                long priceVnd = Math.max(1000L, sec.getLong("price-vnd", 10000L));
                long coinAmount = Math.max(1L, sec.getLong("coin-amount", 15L));
                int weight = Math.max(1, sec.getInt("weight", 10));
                List<String> lore = sec.getStringList("lore");
                loadedOffers.put(key, new FlashOfferTemplate(
                        key, mat, name, priceVnd, coinAmount, weight, List.copyOf(lore)
                ));
            }
        }

        Map<String, PromoDealPackage> loadedDeals = new LinkedHashMap<>();
        Set<Integer> usedDealSlots = new HashSet<>();
        ConfigurationSection dealSec = yaml.getConfigurationSection("promo-deals");
        if (dealSec != null) {
            for (String key : dealSec.getKeys(false)) {
                ConfigurationSection sec = dealSec.getConfigurationSection(key);
                if (sec == null) {
                    continue;
                }
                int rawSlot = sec.getInt("slot", -1);
                if (rawSlot < 27 || rawSlot >= 45) {
                    plugin.getLogger().warning("packages.yml: promo-deals." + key + " has invalid slot " + rawSlot + " (must be 27..44, skipping).");
                    continue;
                }
                if (!usedDealSlots.add(rawSlot)) {
                    plugin.getLogger().warning("packages.yml: promo-deals." + key + " duplicates slot " + rawSlot + " (skipping).");
                    continue;
                }
                Material mat = parseMaterial(sec.getString("material", "EMERALD"), Material.EMERALD);
                String name = sec.getString("name", "&d" + key);
                long price = Math.max(1L, sec.getLong("price", 10L));
                int maxPerPlayer = sec.getInt("max-per-player", -1);
                int globalStock = sec.getInt("global-stock", -1);
                String rawStart = sec.getString("start-at", "");
                String rawEnd = sec.getString("end-at", "");
                Long startAt = TimeUtil.parseConfigDateTime(rawStart, zone);
                Long endAt = TimeUtil.parseConfigDateTime(rawEnd, zone);
                if (rawStart != null && !rawStart.isBlank() && startAt == null) {
                    plugin.getLogger().warning("packages.yml: promo-deals." + key + " has invalid start-at '" + rawStart + "' (expected yyyy-MM-dd HH:mm).");
                }
                if (rawEnd != null && !rawEnd.isBlank() && endAt == null) {
                    plugin.getLogger().warning("packages.yml: promo-deals." + key + " has invalid end-at '" + rawEnd + "' (expected yyyy-MM-dd HH:mm).");
                }
                List<String> lore = sec.getStringList("lore");
                List<String> cmds = sec.getStringList("console-commands");
                loadedDeals.put(key, new PromoDealPackage(
                        key, rawSlot, mat, name, price, maxPerPlayer, globalStock,
                        startAt, endAt, List.copyOf(lore), List.copyOf(cmds)
                ));
            }
        }

        this.topUpPackages = Collections.unmodifiableMap(loadedTopUps);
        this.flashOffers = Collections.unmodifiableMap(loadedOffers);
        this.promoDeals = Collections.unmodifiableMap(loadedDeals);
    }

    public List<TopUpPackage> topUpPackages() {
        return new ArrayList<>(topUpPackages.values());
    }

    public TopUpPackage getTopUpById(String id) {
        return topUpPackages.get(id);
    }

    public TopUpPackage getTopUpBySlot(int slot) {
        for (TopUpPackage pkg : topUpPackages.values()) {
            if (pkg.slot() == slot) {
                return pkg;
            }
        }
        return null;
    }

    public List<FlashOfferTemplate> flashOffers() {
        return new ArrayList<>(flashOffers.values());
    }

    public FlashOfferTemplate getFlashOfferById(String id) {
        return flashOffers.get(id);
    }

    public FlashOfferTemplate pickRandomFlashOffer() {
        List<FlashOfferTemplate> list = flashOffers();
        if (list.isEmpty()) {
            return null;
        }
        long totalWeight = 0L;
        for (FlashOfferTemplate t : list) {
            long w = Math.max(1, t.weight());
            totalWeight = (totalWeight > Long.MAX_VALUE - w) ? Long.MAX_VALUE : totalWeight + w;
        }
        long roll = ThreadLocalRandom.current().nextLong(totalWeight);
        long cursor = 0L;
        for (FlashOfferTemplate t : list) {
            cursor += Math.max(1, t.weight());
            if (roll < cursor) {
                return t;
            }
        }
        return list.get(0);
    }

    public List<PromoDealPackage> promoDeals() {
        return new ArrayList<>(promoDeals.values());
    }

    public PromoDealPackage getDealBySlot(int slot) {
        for (PromoDealPackage pkg : promoDeals.values()) {
            if (pkg.slot() == slot) {
                return pkg;
            }
        }
        return null;
    }

    public PromoDealPackage getDealById(String id) {
        return promoDeals.get(id);
    }

    private static Material parseMaterial(String name, Material fallback) {
        if (name == null || name.isBlank()) {
            return fallback;
        }
        Material mat = Material.matchMaterial(name.trim());
        return mat != null ? mat : fallback;
    }
}
