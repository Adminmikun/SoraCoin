package vn.soramc.soracoin.gui;

import com.destroystokyo.paper.profile.PlayerProfile;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.plugin.IllegalPluginAccessException;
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
import vn.soramc.soracoin.model.DailySubscription;
import vn.soramc.soracoin.model.PersonalOffer;
import vn.soramc.soracoin.model.PromoDealPackage;
import vn.soramc.soracoin.model.TopEntry;
import vn.soramc.soracoin.model.TopUpPackage;
import vn.soramc.soracoin.model.TransactionRecord;
import vn.soramc.soracoin.service.CoinService;
import vn.soramc.soracoin.service.OfferAndPackageService;
import vn.soramc.soracoin.util.TextUtil;
import vn.soramc.soracoin.util.TimeUtil;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Collections;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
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
    private final OfferAndPackageService offerService;
    private final Map<UUID, Long> openSequence = new ConcurrentHashMap<>();
    private final AtomicLong seqCounter = new AtomicLong();

    public GuiManager(
            SoraCoinPlugin plugin,
            ConfigManager config,
            PackageManager packages,
            CoinService coinService,
            OfferAndPackageService offerService
    ) {
        this.plugin = plugin;
        this.config = config;
        this.packages = packages;
        this.coinService = coinService;
        this.offerService = offerService;
    }

    private long nextOpenToken(UUID uuid) {
        long token = seqCounter.incrementAndGet();
        openSequence.put(uuid, token);
        return token;
    }

    private boolean isCurrentToken(UUID uuid, long token) {
        return Objects.equals(openSequence.get(uuid), token);
    }

    public void clearOpenSequence(UUID uuid) {
        openSequence.remove(uuid);
    }

    public void openMainMenu(Player player) {
        UUID uuid = player.getUniqueId();
        String playerName = player.getName();
        long token = nextOpenToken(uuid);
        CompletableFuture<AccountData> accFuture = coinService.loadAccountAsync(uuid, playerName);
        CompletableFuture<CoinService.RankSnapshot> rankFuture = coinService.getRankSnapshotAsync(uuid);

        CompletableFuture.allOf(accFuture, rankFuture).thenRun(() -> {
            AccountData acc = accFuture.join();
            CoinService.RankSnapshot rank = rankFuture.join();
            runSync(() -> {
                if (!player.isOnline() || !isCurrentToken(uuid, token)) {
                    return;
                }
                SoraCoinGuiHolder holder = new SoraCoinGuiHolder(SoraCoinGuiHolder.ViewType.MAIN, 1, null);
                Inventory inv = Bukkit.createInventory(holder, 27, TextUtil.guiText(config.guiTitle("main-title", "&6&lVÍ SORA COIN")));
                holder.setInventory(inv);

                String balRankStr = rank.balanceRank() > 0 ? "#" + rank.balanceRank() : "Chưa có hạng";
                String depRankStr = rank.depositRank() > 0 ? "#" + rank.depositRank() : "Chưa có hạng";

                // Symmetrical 6-button row 1: left (10, 11, 12), center gap (13), right (14, 15, 16)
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
                                    "&7nạp Sora Coin và nhận chuyển khoản.",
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
                    inv.setItem(14, buildItem(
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
                    inv.setItem(15, buildItem(
                            Material.EMERALD,
                            "&b&lGÓI NẠP MỚI",
                            List.of(
                                    "&7Xem bảng giá Gói Tân Thủ, Thẻ Tuần,",
                                    "&7Thẻ Premium và hướng dẫn tạo ticket.",
                                    "",
                                    "&e▶ Bấm để xem gói nạp"
                            )
                    ));
                    inv.setItem(16, buildItem(
                            Material.DIAMOND,
                            "&d&lGÓI ƯU ĐÃI & THẺ NẠP",
                            List.of(
                                    "&7Xem Ưu Đãi Riêng (thính 12-24h),",
                                    "&7tiến độ Thẻ Tuần / Thẻ Premium của bạn.",
                                    "",
                                    "&e▶ Bấm để xem ưu đãi"
                            )
                    ));
                }

                inv.setItem(22, buildItem(Material.BARRIER, "&c&lĐÓNG MENU", List.of("&7Bấm để đóng ví Sora Coin.")));

                player.openInventory(inv);
            });
        }).exceptionally(ex -> handleAsyncFailure(player, "Không thể mở menu ví cho " + playerName, ex));
    }

    public void openHistory(Player player, boolean incoming, int page) {
        UUID uuid = player.getUniqueId();
        String playerName = player.getName();
        long token = nextOpenToken(uuid);
        int pageSize = Math.max(1, Math.min(36, config.historyPageSize()));
        coinService.getHistoryPageAsync(uuid, incoming, page, pageSize).thenAccept(hp ->
                runSync(() -> {
                    if (!player.isOnline() || !isCurrentToken(uuid, token)) {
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
        ).exceptionally(ex -> handleAsyncFailure(player, "Không thể mở lịch sử giao dịch cho " + playerName, ex));
    }

    public void openLeaderboard(Player player, boolean byDeposit) {
        UUID uuid = player.getUniqueId();
        String playerName = player.getName();
        long token = nextOpenToken(uuid);
        boolean cacheEmpty = (byDeposit ? coinService.getCachedTopDeposited() : coinService.getCachedTopBalance()).isEmpty();
        CompletableFuture<Void> refresh = cacheEmpty ? coinService.refreshLeaderboardsAsync() : CompletableFuture.completedFuture(null);
        CompletableFuture<AccountData> accFuture = coinService.loadAccountAsync(uuid, playerName);
        CompletableFuture<CoinService.RankSnapshot> rankFuture = coinService.getRankSnapshotAsync(uuid);

        CompletableFuture.allOf(refresh, accFuture, rankFuture).thenRun(() -> {
            List<TopEntry> entries = byDeposit ? coinService.getCachedTopDeposited() : coinService.getCachedTopBalance();
            AccountData myAcc = accFuture.join();
            CoinService.RankSnapshot myRank = rankFuture.join();

            runSync(() -> {
                if (!player.isOnline() || !isCurrentToken(uuid, token)) {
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
        }).exceptionally(ex -> handleAsyncFailure(player, "Không thể mở bảng xếp hạng cho " + playerName, ex));
    }

    public void openTopUpPackages(Player player) {
        nextOpenToken(player.getUniqueId());
        SoraCoinGuiHolder holder = new SoraCoinGuiHolder(SoraCoinGuiHolder.ViewType.TOPUP_PACKAGES, 1, null);
        Inventory inv = Bukkit.createInventory(holder, 27, TextUtil.guiText(config.guiTitle("topup-packages-title", "&b&lGÓI NẠP MỚI")));
        holder.setInventory(inv);

        for (TopUpPackage pkg : packages.topUpPackages()) {
            inv.setItem(pkg.slot(), buildItem(pkg.material(), pkg.displayName(), pkg.lore()));
        }
        inv.setItem(22, buildItem(Material.BARRIER, "&c&lQuay lại Ví", List.of("&7Trở về menu chính /coin")));
        player.openInventory(inv);
    }

    /**
     * Shows the player's Personal Flash Offer ("Thính Ưu Đãi Riêng"), their active Daily Login Cards
     * (Thẻ Tuần / Thẻ Premium), and any optional coin-bought Promo Deals.
     */
    public void openPromoDeals(Player player) {
        UUID uuid = player.getUniqueId();
        String playerName = player.getName();
        long token = nextOpenToken(uuid);
        List<PromoDealPackage> deals = packages.promoDeals();
        CompletableFuture<Optional<PersonalOffer>> offerFuture = offerService.getActiveOfferAsync(uuid);
        CompletableFuture<List<DailySubscription>> subsFuture = offerService.getActiveSubscriptionsAsync(uuid);

        Map<String, CompletableFuture<CoinService.DealCounts>> dealFutures = new HashMap<>();
        for (PromoDealPackage deal : deals) {
            dealFutures.put(deal.id(), coinService.getDealCountsAsync(deal.id(), uuid));
        }

        List<CompletableFuture<?>> all = new ArrayList<>();
        all.add(offerFuture);
        all.add(subsFuture);
        all.addAll(dealFutures.values());

        CompletableFuture.allOf(all.toArray(new CompletableFuture[0])).thenRun(() ->
                runSync(() -> {
                    if (!player.isOnline() || !isCurrentToken(uuid, token)) {
                        return;
                    }
                    long now = System.currentTimeMillis();
                    String today = offerService.todayYmd();
                    SoraCoinGuiHolder holder = new SoraCoinGuiHolder(SoraCoinGuiHolder.ViewType.PROMO_DEALS, 1, null);
                    Inventory inv = Bukkit.createInventory(holder, 54, TextUtil.guiText(config.guiTitle("promo-deals-title", "&d&lGÓI ƯU ĐÃI SORA COIN")));
                    holder.setInventory(inv);

                    // Slot 11: Personal Flash Offer ("Thính Ưu Đãi Riêng")
                    Optional<PersonalOffer> offerOpt = offerFuture.join();
                    if (offerOpt.isPresent()) {
                        PersonalOffer offer = offerOpt.get();
                        String rem = OfferAndPackageService.formatRemaining(offer.remainingMillis(now));
                        inv.setItem(11, buildItem(
                                Material.CHEST_MINECART,
                                "&6&l★ ƯU ĐÃI RIÊNG CỦA BẠN ★",
                                List.of(
                                        "&e" + offer.title(),
                                        "&7Giá ưu đãi: &a&l" + TextUtil.formatNumber(offer.priceVnd()) + "đ",
                                        "&7Nhận ngay: &e&l" + TextUtil.formatNumber(offer.coinAmount()) + " " + config.currencyShort(),
                                        "&7Thời gian còn lại: &c" + rem,
                                        "",
                                        "&e▶ Bấm để xem hướng dẫn tạo Ticket Discord"
                                )
                        ));
                    } else {
                        inv.setItem(11, buildItem(
                                Material.MINECART,
                                "&7Chưa có Ưu Đãi Riêng",
                                List.of(
                                        "&7Hệ thống sẽ thỉnh thoảng gửi gói",
                                        "&7ưu đãi nạp lẻ siêu hời (12h-24h)",
                                        "&7ngẫu nhiên khi bạn online chơi game!"
                                )
                        ));
                    }

                    // Slots 13, 14, 15: Active Daily Login Cards (Thẻ Tuần / Thẻ Premium)
                    List<DailySubscription> subs = subsFuture.join();
                    if (subs.isEmpty()) {
                        inv.setItem(14, buildItem(
                                Material.BOOK,
                                "&7Chưa có Thẻ Nạp đang chạy",
                                List.of(
                                        "&7Xem &bGói Nạp Mới &7để đăng ký",
                                        "&6Thẻ Tuần (50k) &7hoặc &dThẻ Premium (250k)&7!"
                                )
                        ));
                    } else {
                        int[] subSlots = {13, 14, 15};
                        for (int i = 0; i < Math.min(subs.size(), subSlots.length); i++) {
                            DailySubscription sub = subs.get(i);
                            boolean canClaim = sub.canClaimToday(today);
                            List<String> lore = new ArrayList<>();
                            lore.add("&7Tiến độ: &a" + sub.claimedDays() + "/" + sub.totalDays() + " ngày");
                            lore.add("&7Tổng giá trị: &e" + TextUtil.formatNumber(sub.totalCoins()) + " " + config.currencyShort());
                            lore.add("&7Ngày tiếp theo: &e+" + TextUtil.formatNumber(sub.nextDayCoin()) + " " + config.currencyShort());
                            lore.add("");
                            if (canClaim) {
                                lore.add("&a▶ Hôm nay đã sẵn sàng! Bấm để nhận ngay");
                            } else {
                                lore.add("&7Hôm nay đã nhận. Quay lại vào ngày mai (00:00 UTC+7).");
                            }
                            inv.setItem(subSlots[i], buildItem(
                                    canClaim ? Material.ENCHANTED_BOOK : Material.WRITTEN_BOOK,
                                    "&b&l" + sub.packageName(),
                                    lore
                            ));
                        }
                    }

                    // Optional coin-bought promo deals (slots >= 27 if configured)
                    for (PromoDealPackage deal : deals) {
                        CoinService.DealCounts counts = dealFutures.get(deal.id()).join();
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
        ).exceptionally(ex -> handleAsyncFailure(player, "Không thể mở danh sách gói ưu đãi cho " + playerName, ex));
    }

    public void openConfirmDeal(Player player, PromoDealPackage deal) {
        nextOpenToken(player.getUniqueId());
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

    // --- Admin Player Manager GUIs (/coin manage [player]) ---

    public void openAdminPlayerList(Player admin, int page) {
        UUID adminUuid = admin.getUniqueId();
        String adminName = admin.getName();
        long token = nextOpenToken(adminUuid);

        record OnlineEntry(SoraCoinGuiHolder.TargetRef ref, AccountData accSnapshot) {}
        List<OnlineEntry> online = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID u = p.getUniqueId();
            online.add(new OnlineEntry(new SoraCoinGuiHolder.TargetRef(u, p.getName()), coinService.getCachedAccount(u)));
        }
        int pageSize = 36;
        int maxPage = Math.max(1, (int) Math.ceil(online.size() / (double) pageSize));
        int safePage = Math.max(1, Math.min(page, maxPage));
        int start = (safePage - 1) * pageSize;
        int end = Math.min(online.size(), start + pageSize);
        List<OnlineEntry> slice = List.copyOf(online.subList(start, end));

        Map<UUID, CompletableFuture<Optional<PersonalOffer>>> offerFutures = new HashMap<>();
        Map<UUID, CompletableFuture<List<DailySubscription>>> subFutures = new HashMap<>();
        for (OnlineEntry e : slice) {
            offerFutures.put(e.ref().uuid(), offerService.getActiveOfferAsync(e.ref().uuid()));
            subFutures.put(e.ref().uuid(), offerService.getActiveSubscriptionsAsync(e.ref().uuid()));
        }

        List<CompletableFuture<?>> all = new ArrayList<>();
        all.addAll(offerFutures.values());
        all.addAll(subFutures.values());

        CompletableFuture.allOf(all.toArray(new CompletableFuture[0])).thenRun(() ->
                runSync(() -> {
                    if (!admin.isOnline() || !isCurrentToken(adminUuid, token)) {
                        return;
                    }
                    long now = System.currentTimeMillis();
                    Map<Integer, SoraCoinGuiHolder.TargetRef> slotTargets = new HashMap<>();
                    for (int i = 0; i < slice.size(); i++) {
                        slotTargets.put(i, slice.get(i).ref());
                    }
                    SoraCoinGuiHolder holder = new SoraCoinGuiHolder(
                            SoraCoinGuiHolder.ViewType.ADMIN_PLAYER_LIST, safePage, null,
                            null, null, slotTargets, Collections.emptyMap()
                    );
                    Inventory inv = Bukkit.createInventory(holder, 54, TextUtil.guiText(
                            config.guiTitle("admin-players-title", "&c&lQUẢN LÝ NGƯỜI CHƠI")
                    ));
                    holder.setInventory(inv);

                    if (slice.isEmpty()) {
                        inv.setItem(22, buildItem(Material.BOOK, "&7Không có người chơi online", List.of("&7Dùng /coin manage <tên> để mở người chơi offline.")));
                    } else {
                        for (int i = 0; i < slice.size(); i++) {
                            OnlineEntry e = slice.get(i);
                            UUID targetId = e.ref().uuid();
                            String targetName = e.ref().name();
                            AccountData liveCached = Bukkit.getPlayer(targetId) != null
                                    ? coinService.getCachedAccount(targetId)
                                    : e.accSnapshot();
                            Optional<PersonalOffer> offerOpt = offerFutures.get(targetId).join();
                            List<DailySubscription> subs = subFutures.get(targetId).join();

                            List<String> lore = new ArrayList<>();
                            lore.add("&7Số dư: &e" + TextUtil.formatNumber(liveCached.balance()) + " " + config.currencyShort());
                            lore.add("&7Tổng nạp: &a" + TextUtil.formatNumber(liveCached.totalDeposited()) + " " + config.currencyShort());
                            if (offerOpt.isPresent()) {
                                PersonalOffer o = offerOpt.get();
                                lore.add("&6★ Đang có Ưu Đãi Riêng:");
                                lore.add("&e  " + o.title() + " &7(" + TextUtil.formatNumber(o.priceVnd()) + "đ → " + o.coinAmount() + " SC)");
                                lore.add("&7  Còn lại: &c" + OfferAndPackageService.formatRemaining(o.remainingMillis(now)));
                            } else {
                                lore.add("&8Ưu đãi riêng: Chưa có");
                            }
                            if (!subs.isEmpty()) {
                                lore.add("&bThẻ nạp đang chạy: &f" + subs.size() + " thẻ");
                            }
                            lore.add("");
                            lore.add("&e▶ Bấm để quản lý & cấp gói nạp");

                            String titlePrefix = offerOpt.isPresent() ? "&6&l★ &a&l" : "&f&l";
                            inv.setItem(i, buildPlayerHead(targetId, targetName, titlePrefix + targetName, lore));
                        }
                    }

                    if (safePage > 1) {
                        inv.setItem(45, buildItem(Material.ARROW, "&e◀ Trang trước", List.of("&7Trang " + (safePage - 1) + "/" + maxPage)));
                    }
                    inv.setItem(49, buildItem(Material.BARRIER, "&c&lĐóng Menu", List.of("&7Bấm để đóng bảng quản lý.")));
                    if (safePage < maxPage) {
                        inv.setItem(53, buildItem(Material.ARROW, "&eTrang sau ▶", List.of("&7Trang " + (safePage + 1) + "/" + maxPage)));
                    }

                    admin.openInventory(inv);
                })
        ).exceptionally(ex -> handleAsyncFailure(admin, "Không thể mở danh sách người chơi cho Admin " + adminName, ex));
    }

    public void openAdminPlayerDetail(Player admin, UUID targetUuid, String targetName) {
        UUID adminUuid = admin.getUniqueId();
        long token = nextOpenToken(adminUuid);
        CompletableFuture<AccountData> accFuture = coinService.fetchAccountAsync(targetUuid, targetName);
        CompletableFuture<Optional<PersonalOffer>> offerFuture = offerService.getActiveOfferAsync(targetUuid);
        CompletableFuture<List<DailySubscription>> subsFuture = offerService.getActiveSubscriptionsAsync(targetUuid);

        CompletableFuture.allOf(accFuture, offerFuture, subsFuture).thenRun(() -> {
            AccountData acc = accFuture.join();
            Optional<PersonalOffer> offerOpt = offerFuture.join();
            List<DailySubscription> subs = subsFuture.join();

            runSync(() -> {
                if (!admin.isOnline() || !isCurrentToken(adminUuid, token)) {
                    return;
                }
                long now = System.currentTimeMillis();
                List<TopUpPackage> topUps = packages.topUpPackages();
                Map<Integer, String> slotPackages = new HashMap<>();
                int mapSlot = 19;
                for (TopUpPackage pkg : topUps) {
                    if (mapSlot > 25) {
                        break;
                    }
                    slotPackages.put(mapSlot++, pkg.id());
                }
                SoraCoinGuiHolder holder = new SoraCoinGuiHolder(
                        SoraCoinGuiHolder.ViewType.ADMIN_PLAYER_DETAIL, 1, null,
                        new SoraCoinGuiHolder.TargetRef(targetUuid, acc.username()),
                        null, Collections.emptyMap(), slotPackages
                );
                String title = config.guiTitle("admin-manage-player-title", "&c&lQUẢN LÝ: &f%player%")
                        .replace("%player%", acc.username());
                Inventory inv = Bukkit.createInventory(holder, 54, TextUtil.guiText(title));
                holder.setInventory(inv);

                // Slot 4: Player Info
                inv.setItem(4, buildPlayerHead(
                        targetUuid,
                        acc.username(),
                        "&6&l" + acc.username(),
                        List.of(
                                "&7Số dư hiện tại: &e&l" + TextUtil.formatNumber(acc.balance()) + " " + config.currencyShort(),
                                "&7Tổng đã nạp: &a" + TextUtil.formatNumber(acc.totalDeposited()) + " " + config.currencyShort(),
                                "&7Tổng đã tiêu: &c" + TextUtil.formatNumber(acc.totalSpent()) + " " + config.currencyShort()
                        )
                ));

                // Row 2: Personal Flash Offer (Slot 11) + Drop Random Offer Button (Slot 12)
                if (offerOpt.isPresent()) {
                    PersonalOffer o = offerOpt.get();
                    inv.setItem(11, buildItem(
                            Material.CHEST_MINECART,
                            "&a&l[CẤP NGAY] ƯU ĐÃI RIÊNG #" + o.id(),
                            List.of(
                                    "&e" + o.title(),
                                    "&7Giá: &a&l" + TextUtil.formatNumber(o.priceVnd()) + "đ",
                                    "&7Nhận: &e&l+" + TextUtil.formatNumber(o.coinAmount()) + " " + config.currencyShort(),
                                    "&7Thời gian còn lại: &c" + OfferAndPackageService.formatRemaining(o.remainingMillis(now)),
                                    "",
                                    "&a▶ Bấm để CẤP GÓI ƯU ĐÃI này cho " + acc.username()
                            )
                    ));
                } else {
                    inv.setItem(11, buildItem(
                            Material.MINECART,
                            "&7Chưa có Ưu Đãi Riêng",
                            List.of("&7Người chơi này hiện không có gói thính nào đang mở.")
                    ));
                }

                inv.setItem(12, buildItem(
                        Material.FIREWORK_ROCKET,
                        "&e&lTHẢ THÍNH NGẪU NHIÊN (12-24h)",
                        List.of(
                                "&7Gửi ngay 1 gói Ưu Đãi Riêng ngẫu nhiên",
                                "&7tới khung chat của &f" + acc.username() + "&7.",
                                "",
                                "&e▶ Bấm để thả thính ngay"
                        )
                ));

                // Row 3 (Slots 19..25): Quick Grant Configured Top-Up Packages
                int slot = 19;
                for (TopUpPackage pkg : topUps) {
                    if (slot > 25) {
                        break;
                    }
                    List<String> lore = new ArrayList<>();
                    lore.add("&7Mã gói: &f" + pkg.id());
                    lore.add("&7Giá hiển thị: &a" + TextUtil.formatNumber(pkg.priceVnd()) + "đ");
                    if (pkg.isDailyCard()) {
                        lore.add("&7Loại: &bThẻ đăng nhập " + pkg.totalDays() + " ngày");
                        lore.add("&7Tổng coin: &e" + TextUtil.formatNumber(pkg.totalCoins()) + " " + config.currencyShort()
                                + " &8(Ngày 1: +" + pkg.dailyCoins().get(0) + " SC)");
                    } else {
                        lore.add("&7Loại: &aCộng ngay 1 lần");
                        lore.add("&7Nhận ngay: &e+" + TextUtil.formatNumber(pkg.instantCoins()) + " " + config.currencyShort());
                    }
                    lore.add("");
                    lore.add("&a▶ Bấm để CẤP GÓI này + kích hoạt thông báo");
                    inv.setItem(slot++, buildItem(pkg.material(), "&a&l[CẤP] " + TextUtil.stripColor(pkg.displayName()), lore));
                }

                // Row 4 (Slots 28..34): Active Daily Subscriptions of target
                int subSlot = 28;
                for (DailySubscription sub : subs) {
                    if (subSlot > 34) {
                        break;
                    }
                    inv.setItem(subSlot++, buildItem(
                            Material.ENCHANTED_BOOK,
                            "&b&l" + sub.packageName(),
                            List.of(
                                    "&7Tiến độ: &a" + sub.claimedDays() + "/" + sub.totalDays() + " ngày",
                                    "&7Nhận gần nhất: &f" + sub.lastClaimDate(),
                                    "&7Cấp bởi: &f" + sub.grantedBy()
                            )
                    ));
                }

                inv.setItem(49, buildItem(Material.BARRIER, "&c&lQuay lại Danh Sách", List.of("&7Trở về danh sách người chơi online.")));
                admin.openInventory(inv);
            });
        }).exceptionally(ex -> handleAsyncFailure(admin, "Không thể mở quản lý người chơi " + targetName, ex));
    }

    public void openAdminConfirmGrant(
            Player admin,
            SoraCoinGuiHolder.GrantContext grantContext,
            String packageLabel,
            long priceVnd,
            long totalCoins,
            int totalDays,
            String targetName
    ) {
        nextOpenToken(admin.getUniqueId());
        SoraCoinGuiHolder holder = new SoraCoinGuiHolder(
                SoraCoinGuiHolder.ViewType.ADMIN_CONFIRM_GRANT, 1, null,
                null, grantContext, Collections.emptyMap(), Collections.emptyMap()
        );
        Inventory inv = Bukkit.createInventory(holder, 27, TextUtil.guiText(
                config.guiTitle("admin-confirm-grant-title", "&a&lXÁC NHẬN CẤP GÓI")
        ));
        holder.setInventory(inv);

        List<String> infoLore = new ArrayList<>();
        infoLore.add("&7Người nhận: &f&l" + targetName);
        infoLore.add("&7Gói: &e" + packageLabel);
        infoLore.add("&7Giá trị: &a" + TextUtil.formatNumber(priceVnd) + "đ");
        infoLore.add("&7Tổng Sora Coin: &e&l+" + TextUtil.formatNumber(totalCoins) + " " + config.currencyShort());
        if (totalDays > 1) {
            infoLore.add("&7Hình thức: &bChia " + totalDays + " ngày đăng nhập (cộng Ngày 1 ngay)");
        } else {
            infoLore.add("&7Hình thức: &aCộng toàn bộ ngay lập tức");
        }

        inv.setItem(11, buildItem(Material.LIME_CONCRETE, "&a&lXÁC NHẬN CẤP GÓI", infoLore));
        inv.setItem(13, buildItem(Material.NETHER_STAR, "&6&l" + packageLabel, infoLore));
        inv.setItem(15, buildItem(Material.RED_CONCRETE, "&c&lHỦY BỎ", List.of("&7Quay lại trang quản lý " + targetName)));
        admin.openInventory(inv);
    }

    private Void handleAsyncFailure(Player player, String context, Throwable ex) {
        plugin.getLogger().log(Level.SEVERE, "[SoraCoin] " + context, ex);
        runSync(() -> {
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

    private void runSync(Runnable task) {
        if (!plugin.isEnabled()) {
            return;
        }
        try {
            Bukkit.getScheduler().runTask(plugin, task);
        } catch (IllegalPluginAccessException ignored) {
        }
    }
}
