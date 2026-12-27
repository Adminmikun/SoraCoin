package vn.soramc.soracoin.gui;

import com.destroystokyo.paper.profile.PlayerProfile;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import vn.soramc.soracoin.SoraCoinPlugin;
import vn.soramc.soracoin.config.ConfigManager;
import vn.soramc.soracoin.config.PackageManager;
import vn.soramc.soracoin.model.AccountData;
import vn.soramc.soracoin.model.PromoDealPackage;
import vn.soramc.soracoin.model.TopEntry;
import vn.soramc.soracoin.model.TopUpPackage;
import vn.soramc.soracoin.model.TransactionRecord;
import vn.soramc.soracoin.service.CoinService;
import vn.soramc.soracoin.util.TextUtil;
import vn.soramc.soracoin.util.TimeUtil;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

/**
 * Clean, zero-glass-pane GUI builder optimized for unified Java & Bedrock (Geyser) cross-play.
 */
public final class GuiManager {
    private final SoraCoinPlugin plugin;
    private final ConfigManager config;
    private final PackageManager packages;
    private final CoinService coinService;

    public GuiManager(
            SoraCoinPlugin plugin,
            ConfigManager config,
            PackageManager packages,
            CoinService coinService
    ) {
        this.plugin = plugin;
        this.config = config;
        this.packages = packages;
        this.coinService = coinService;
    }

    public void openMainMenu(Player player) {
        UUID uuid = player.getUniqueId();
        CompletableFuture<AccountData> accFuture = coinService.loadAccountAsync(uuid, player.getName());
        CompletableFuture<CoinService.RankSnapshot> rankFuture = coinService.getRankSnapshotAsync(uuid);

        CompletableFuture.allOf(accFuture, rankFuture).thenRun(() -> {
            AccountData acc = accFuture.join();
            CoinService.RankSnapshot rank = rankFuture.join();
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) {
                    return;
                }
                SoraCoinGuiHolder holder = new SoraCoinGuiHolder(SoraCoinGuiHolder.ViewType.MAIN, 1, null);
                Inventory inv = Bukkit.createInventory(holder, 27, TextUtil.guiText(config.guiTitle("main-title", "&6&lVÍ SORA COIN")));
                holder.setInventory(inv);

                String balRankStr = rank.balanceRank() > 0 ? "#" + rank.balanceRank() : "Chưa có hạng";
                String depRankStr = rank.depositRank() > 0 ? "#" + rank.depositRank() : "Chưa có hạng";

                // Row 1 (slots 10..16): only render buttons the player has permission to use (empty slots stay AIR)
                List<String> walletLore = new ArrayList<>();
                walletLore.add("&7Chủ ví: &f" + player.getName());
                walletLore.add("&7Số dư hiện tại: &e&l" + TextUtil.formatNumber(acc.balance()) + " " + config.currencyShort());
                walletLore.add("&7Tổng đã nạp: &a" + TextUtil.formatNumber(acc.totalDeposited()) + " " + config.currencyShort());
                walletLore.add("&7Tổng đã tiêu: &c" + TextUtil.formatNumber(acc.totalSpent()) + " " + config.currencyShort());
                walletLore.add("");
                walletLore.add("&7Hạng Top Coin: &e" + balRankStr);
                walletLore.add("&7Hạng Top Nạp: &6" + depRankStr);
                if (player.hasPermission("soracoin.pay")) {
                    walletLore.add("");
                    walletLore.add("&8Chuyển coin: /coin pay <tên> <số>");
                }
                inv.setItem(10, buildItem(Material.SUNFLOWER, "&6&lVÍ TIỀN SORA COIN", walletLore));

                if (player.hasPermission("soracoin.history")) {
                    inv.setItem(11, buildItem(
                            Material.LIME_DYE,
                            "&a&lLỊCH SỬ NẠP",
                            List.of(
                                    "&7Xem chi tiết tất cả các lần",
                                    "&7nạp Sora Coin, nhập code và nhận coin.",
                                    "",
                                    "&e▶ Bấm để xem lịch sử nạp"
                            )
                    ));
                    inv.setItem(12, buildItem(
                            Material.RED_DYE,
                            "&c&lLỊCH SỬ TIÊU",
                            List.of(
                                    "&7Xem chi tiết mọi khoản đã tiêu",
                                    "&7mua gói, rank, pass hoặc chuyển coin.",
                                    "",
                                    "&e▶ Bấm để xem lịch sử tiêu"
                            )
                    ));
                }

                if (player.hasPermission("soracoin.top")) {
                    inv.setItem(13, buildItem(
                            Material.GOLD_BLOCK,
                            "&e&lBẢNG TOP & TOP COIN",
                            List.of(
                                    "&7Xem Top Coin đang giữ và",
                                    "&7Top Đại Gia Nạp toàn server.",
                                    "",
                                    "&e▶ Bấm để mở bảng xếp hạng"
                            )
                    ));
                }

                if (player.hasPermission("soracoin.packages")) {
                    inv.setItem(14, buildItem(
                            Material.EMERALD,
                            "&b&lGÓI NẠP MỚI",
                            List.of(
                                    "&7Xem các gói nạp Sora Coin mới nhất",
                                    "&7và mở hướng dẫn nạp nhanh (/nap).",
                                    "",
                                    "&e▶ Bấm để xem gói nạp"
                            )
                    ));
                    inv.setItem(15, buildItem(
                            Material.DIAMOND,
                            "&d&lGÓI ƯU ĐÃI",
                            List.of(
                                    "&7Các gói combo giảm giá mua trực tiếp",
                                    "&7bằng Sora Coin có giới hạn.",
                                    "",
                                    "&e▶ Bấm để xem ưu đãi"
                            )
                    ));
                }

                if (player.hasPermission("soracoin.code.redeem")) {
                    inv.setItem(16, buildItem(
                            Material.PAPER,
                            "&e&lNHẬP CODE NẠP",
                            List.of(
                                    "&7Đã có mã nạp 1 lượt từ Admin?",
                                    "&7Bấm vào đây rồi gõ mã vào chat",
                                    "&7(tin nhắn sẽ được ẩn bảo mật).",
                                    "",
                                    "&e▶ Bấm để nhập mã nạp"
                            )
                    ));
                }

                inv.setItem(22, buildItem(Material.BARRIER, "&c&lĐÓNG MENU", List.of("&7Bấm để đóng ví Sora Coin.")));

                player.openInventory(inv);
            });
        }).exceptionally(ex -> handleAsyncFailure(player, "Không thể mở menu ví cho " + player.getName(), ex));
    }

    public void openHistory(Player player, boolean incoming, int page) {
        UUID uuid = player.getUniqueId();
        int pageSize = config.historyPageSize();
        coinService.getHistoryPageAsync(uuid, incoming, page, pageSize).thenAccept(hp ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!player.isOnline()) {
                        return;
                    }
                    SoraCoinGuiHolder.ViewType type = incoming
                            ? SoraCoinGuiHolder.ViewType.DEPOSIT_HISTORY
                            : SoraCoinGuiHolder.ViewType.SPEND_HISTORY;
                    String titleKey = incoming ? "deposit-history-title" : "spend-history-title";
                    String fallback = incoming ? "&a&lLỊCH SỬ NẠP &7(Trang %page%)" : "&c&lLỊCH SỬ TIÊU &7(Trang %page%)";
                    String title = config.guiTitle(titleKey, fallback).replace("%page%", String.valueOf(hp.page()));

                    SoraCoinGuiHolder holder = new SoraCoinGuiHolder(type, hp.page(), null);
                    Inventory inv = Bukkit.createInventory(holder, 54, TextUtil.guiText(title));
                    holder.setInventory(inv);

                    String tzLabel = formatZoneOffset(System.currentTimeMillis());

                    if (hp.records().isEmpty()) {
                        inv.setItem(22, buildItem(
                                Material.BOOK,
                                "&7Chưa có giao dịch nào",
                                List.of(incoming ? "&7Bạn chưa có lịch sử nạp nào." : "&7Bạn chưa có lịch sử tiêu nào.")
                        ));
                    } else {
                        int slot = 0;
                        for (TransactionRecord rec : hp.records()) {
                            if (slot >= 36) {
                                break;
                            }
                            String sign = incoming ? "&a+" : "&c-";
                            Material icon = incoming ? Material.GOLD_INGOT : Material.PAPER;
                            String timeText = TimeUtil.formatDateTime(rec.createdAtEpochMillis(), config.zoneId());
                            inv.setItem(slot++, buildItem(
                                    icon,
                                    sign + TextUtil.formatNumber(rec.amount()) + " " + config.currencyShort(),
                                    List.of(
                                            "&7Nội dung: &f" + rec.reason(),
                                            "&7Loại: &e" + formatTxType(rec.type().name()),
                                            "&7Số dư sau GD: &e" + TextUtil.formatNumber(rec.balanceAfter()) + " " + config.currencyShort(),
                                            "&7Thời gian: &b" + timeText + " &8(" + tzLabel + ")"
                                    )
                            ));
                        }
                    }

                    if (hp.page() > 1) {
                        inv.setItem(45, buildItem(Material.ARROW, "&e◀ Trang trước", List.of("&7Trang " + (hp.page() - 1) + "/" + hp.maxPage())));
                    }
                    inv.setItem(48, buildItem(
                            incoming ? Material.RED_DYE : Material.LIME_DYE,
                            incoming ? "&c&lXem Lịch Sử Tiêu" : "&a&lXem Lịch Sử Nạp",
                            List.of("&7Bấm để chuyển nhanh giữa 2 bảng lịch sử.")
                    ));
                    inv.setItem(49, buildItem(Material.BARRIER, "&c&lQuay lại Ví", List.of("&7Trở về menu chính /coin")));
                    if (hp.page() < hp.maxPage()) {
                        inv.setItem(53, buildItem(Material.ARROW, "&eTrang sau ▶", List.of("&7Trang " + (hp.page() + 1) + "/" + hp.maxPage())));
                    }

                    player.openInventory(inv);
                })
        ).exceptionally(ex -> handleAsyncFailure(player, "Không thể mở lịch sử giao dịch cho " + player.getName(), ex));
    }

    public void openLeaderboard(Player player, boolean byDeposit) {
        UUID uuid = player.getUniqueId();
        boolean cacheEmpty = (byDeposit ? coinService.getCachedTopDeposited() : coinService.getCachedTopBalance()).isEmpty();
        CompletableFuture<Void> refresh = cacheEmpty ? coinService.refreshLeaderboardsAsync() : CompletableFuture.completedFuture(null);
        CompletableFuture<AccountData> accFuture = coinService.loadAccountAsync(uuid, player.getName());
        CompletableFuture<CoinService.RankSnapshot> rankFuture = coinService.getRankSnapshotAsync(uuid);

        CompletableFuture.allOf(refresh, accFuture, rankFuture).thenRun(() -> {
            List<TopEntry> entries = byDeposit ? coinService.getCachedTopDeposited() : coinService.getCachedTopBalance();
            AccountData myAcc = accFuture.join();
            CoinService.RankSnapshot myRank = rankFuture.join();

            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) {
                    return;
                }
                SoraCoinGuiHolder.ViewType type = byDeposit
                        ? SoraCoinGuiHolder.ViewType.TOP_DEPOSIT
                        : SoraCoinGuiHolder.ViewType.TOP_BALANCE;
                String title = byDeposit
                        ? config.guiTitle("top-deposit-title", "&6&lTOP ĐẠI GIA NẠP &7(Tích lũy)")
                        : config.guiTitle("top-balance-title", "&e&lTOP SORA COIN &7(Đang giữ)");

                SoraCoinGuiHolder holder = new SoraCoinGuiHolder(type, 1, null);
                Inventory inv = Bukkit.createInventory(holder, 54, TextUtil.guiText(title));
                holder.setInventory(inv);

                if (entries.isEmpty()) {
                    inv.setItem(22, buildItem(Material.CLOCK, "&7Chưa có dữ liệu xếp hạng", List.of("&7Hãy là người đầu tiên lên bảng top!")));
                } else {
                    int maxShow = Math.min(36, entries.size());
                    for (int i = 0; i < maxShow; i++) {
                        TopEntry e = entries.get(i);
                        String rankColor = switch (e.rank()) {
                            case 1 -> "&6&l";
                            case 2 -> "&f&l";
                            case 3 -> "&c&l";
                            default -> "&e";
                        };
                        String label = byDeposit ? "Tổng đã nạp: &a" : "Coin đang giữ: &e";
                        inv.setItem(i, buildPlayerHead(
                                e.uuid(),
                                e.username(),
                                rankColor + "#" + e.rank() + " &f" + e.username(),
                                List.of(
                                        "&7" + label + TextUtil.formatNumber(e.amount()) + " " + config.currencyShort()
                                )
                        ));
                    }
                }

                int rankNum = byDeposit ? myRank.depositRank() : myRank.balanceRank();
                long myVal = byDeposit ? myAcc.totalDeposited() : myAcc.balance();
                inv.setItem(47, buildItem(
                        Material.NETHER_STAR,
                        "&b&lHẠNG CỦA BẠN",
                        List.of(
                                "&7Thứ hạng: &e" + (rankNum > 0 ? "#" + rankNum : "Chưa có hạng"),
                                "&7" + (byDeposit ? "Tổng đã nạp: &a" : "Đang giữ: &e") + TextUtil.formatNumber(myVal) + " " + config.currencyShort()
                        )
                ));
                inv.setItem(49, buildItem(Material.BARRIER, "&c&lQuay lại Ví", List.of("&7Trở về menu chính /coin")));
                inv.setItem(51, buildItem(
                        byDeposit ? Material.SUNFLOWER : Material.GOLD_BLOCK,
                        byDeposit ? "&e&lChuyển sang Top Coin Đang Giữ" : "&6&lChuyển sang Top Đại Gia Nạp",
                        List.of("&7Bấm để đổi chế độ bảng xếp hạng.")
                ));

                player.openInventory(inv);
            });
        }).exceptionally(ex -> handleAsyncFailure(player, "Không thể mở bảng xếp hạng cho " + player.getName(), ex));
    }

    public void openTopUpPackages(Player player) {
        SoraCoinGuiHolder holder = new SoraCoinGuiHolder(SoraCoinGuiHolder.ViewType.TOPUP_PACKAGES, 1, null);
        Inventory inv = Bukkit.createInventory(holder, 27, TextUtil.guiText(config.guiTitle("topup-packages-title", "&b&lGÓI NẠP MỚI")));
        holder.setInventory(inv);

        for (TopUpPackage pkg : packages.topUpPackages()) {
            inv.setItem(pkg.slot(), buildItem(pkg.material(), pkg.displayName(), pkg.lore()));
        }
        inv.setItem(22, buildItem(Material.BARRIER, "&c&lQuay lại Ví", List.of("&7Trở về menu chính /coin")));
        player.openInventory(inv);
    }

    public void openPromoDeals(Player player) {
        UUID uuid = player.getUniqueId();
        List<PromoDealPackage> deals = packages.promoDeals();
        Map<String, CompletableFuture<CoinService.DealCounts>> futures = new HashMap<>();
        for (PromoDealPackage deal : deals) {
            futures.put(deal.id(), coinService.getDealCountsAsync(deal.id(), uuid));
        }

        CompletableFuture.allOf(futures.values().toArray(new CompletableFuture[0])).thenRun(() ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!player.isOnline()) {
                        return;
                    }
                    long now = System.currentTimeMillis();
                    SoraCoinGuiHolder holder = new SoraCoinGuiHolder(SoraCoinGuiHolder.ViewType.PROMO_DEALS, 1, null);
                    Inventory inv = Bukkit.createInventory(holder, 54, TextUtil.guiText(config.guiTitle("promo-deals-title", "&d&lGÓI ƯU ĐÃI SORA COIN")));
                    holder.setInventory(inv);

                    for (PromoDealPackage deal : deals) {
                        CoinService.DealCounts counts = futures.get(deal.id()).join();
                        String maxPlayerStr = deal.maxPerPlayer() > 0 ? String.valueOf(deal.maxPerPlayer()) : "∞";
                        String stockMaxStr = deal.globalStock() > 0 ? String.valueOf(deal.globalStock()) : "∞";
                        String stockLeftStr = deal.globalStock() > 0
                                ? String.valueOf(Math.max(0, deal.globalStock() - counts.globalBought()))
                                : "∞";

                        List<String> renderedLore = new ArrayList<>();
                        for (String line : deal.lore()) {
                            renderedLore.add(line
                                    .replace("%bought%", String.valueOf(counts.playerBought()))
                                    .replace("%max_player%", maxPlayerStr)
                                    .replace("%stock_left%", stockLeftStr)
                                    .replace("%stock_max%", stockMaxStr));
                        }
                        if (!deal.isActiveAt(now)) {
                            renderedLore.add("&c[Chưa mở bán hoặc đã hết hạn]");
                        } else if (deal.maxPerPlayer() > 0 && counts.playerBought() >= deal.maxPerPlayer()) {
                            renderedLore.add("&c[Bạn đã mua tối đa gói này]");
                        } else if (deal.globalStock() > 0 && counts.globalBought() >= deal.globalStock()) {
                            renderedLore.add("&c[Đã hết tồn kho toàn server]");
                        }
                        inv.setItem(deal.slot(), buildItem(deal.material(), deal.displayName(), renderedLore));
                    }

                    inv.setItem(49, buildItem(Material.BARRIER, "&c&lQuay lại Ví", List.of("&7Trở về menu chính /coin")));
                    player.openInventory(inv);
                })
        ).exceptionally(ex -> handleAsyncFailure(player, "Không thể mở danh sách gói ưu đãi cho " + player.getName(), ex));
    }

    public void openConfirmDeal(Player player, PromoDealPackage deal) {
        SoraCoinGuiHolder holder = new SoraCoinGuiHolder(SoraCoinGuiHolder.ViewType.CONFIRM_DEAL, 1, deal.id());
        Inventory inv = Bukkit.createInventory(holder, 27, TextUtil.guiText(config.guiTitle("confirm-title", "&e&lXÁC NHẬN MUA GÓI")));
        holder.setInventory(inv);

        inv.setItem(11, buildItem(
                Material.LIME_CONCRETE,
                "&a&lXÁC NHẬN MUA",
                List.of(
                        "&7Gói: " + deal.displayName(),
                        "&7Giá: &e&l" + TextUtil.formatNumber(deal.price()) + " " + config.currencyShort(),
                        "",
                        "&a▶ Bấm để thanh toán ngay"
                )
        ));
        inv.setItem(13, buildItem(deal.material(), deal.displayName(), List.of("&7Giá thanh toán: &e" + TextUtil.formatNumber(deal.price()) + " " + config.currencyShort())));
        inv.setItem(15, buildItem(
                Material.RED_CONCRETE,
                "&c&lHỦY BỎ",
                List.of("&7Quay lại danh sách Gói Ưu Đãi.")
        ));

        player.openInventory(inv);
    }

    private Void handleAsyncFailure(Player player, String context, Throwable ex) {
        plugin.getLogger().log(Level.SEVERE, "[SoraCoin] " + context, ex);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) {
                player.sendMessage(TextUtil.color(config.msg("database-error")));
            }
        });
        return null;
    }

    private String formatZoneOffset(long epochMillis) {
        String id = Instant.ofEpochMilli(epochMillis).atZone(config.zoneId()).getOffset().getId();
        return "Z".equals(id) ? "UTC+0" : "UTC" + id;
    }

    private static ItemStack buildItem(Material material, String name, List<String> loreLines) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(TextUtil.guiText(name));
            if (loreLines != null && !loreLines.isEmpty()) {
                List<Component> lore = new ArrayList<>(loreLines.size());
                for (String line : loreLines) {
                    lore.add(TextUtil.guiText(line));
                }
                meta.lore(lore);
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }

    /**
     * Uses Paper's non-blocking createProfile(uuid, name) so offline player heads never stall the main thread.
     */
    private static ItemStack buildPlayerHead(UUID uuid, String username, String name, List<String> loreLines) {
        ItemStack stack = new ItemStack(Material.PLAYER_HEAD);
        ItemMeta meta = stack.getItemMeta();
        if (meta instanceof SkullMeta skullMeta) {
            PlayerProfile profile = Bukkit.createProfile(uuid, username);
            profile.completeFromCache();
            skullMeta.setPlayerProfile(profile);
            skullMeta.displayName(TextUtil.guiText(name));
            if (loreLines != null && !loreLines.isEmpty()) {
                List<Component> lore = new ArrayList<>(loreLines.size());
                for (String line : loreLines) {
                    lore.add(TextUtil.guiText(line));
                }
                skullMeta.lore(lore);
            }
            stack.setItemMeta(skullMeta);
        }
        return stack;
    }

    private static String formatTxType(String raw) {
        return switch (raw) {
            case "DEPOSIT" -> "Nạp Sora Coin";
            case "CODE_DEPOSIT" -> "Nhập Code Nạp";
            case "CODE_BONUS" -> "Nhập Code Tặng";
            case "ADMIN_GIVE" -> "Admin Cộng";
            case "PAY_RECEIVE" -> "Nhận Chuyển Khoản";
            case "MIGRATE" -> "Chuyển Từ PlayerPoints";
            case "DEAL_BUY" -> "Mua Gói Ưu Đãi";
            case "PAY_SEND" -> "Chuyển Khoản Đi";
            case "ADMIN_TAKE" -> "Admin Trừ";
            case "SPEND" -> "Chi Tiêu Shop";
            case "ADMIN_SET" -> "Admin Đặt Số Dư";
            case "ADMIN_RESET" -> "Admin Reset";
            default -> raw;
        };
    }
}
