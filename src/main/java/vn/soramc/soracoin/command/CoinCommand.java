package vn.soramc.soracoin.command;

import org.bukkit.Bukkit;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import vn.soramc.soracoin.SoraCoinPlugin;
import vn.soramc.soracoin.api.event.SoraCoinDepositEvent;
import vn.soramc.soracoin.config.ConfigManager;
import vn.soramc.soracoin.config.PackageManager;
import vn.soramc.soracoin.gui.GuiManager;
import vn.soramc.soracoin.hook.PlayerPointsMigrator;
import vn.soramc.soracoin.model.AccountData;
import vn.soramc.soracoin.model.FlashOfferTemplate;
import vn.soramc.soracoin.model.PersonalOffer;
import vn.soramc.soracoin.model.TopEntry;
import vn.soramc.soracoin.model.TopUpPackage;
import vn.soramc.soracoin.model.TransactionRecord;
import vn.soramc.soracoin.model.TransactionType;
import vn.soramc.soracoin.service.CoinService;
import vn.soramc.soracoin.service.OfferAndPackageService;
import vn.soramc.soracoin.util.TextUtil;
import vn.soramc.soracoin.util.TimeUtil;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

public final class CoinCommand implements CommandExecutor, TabCompleter {
    private final SoraCoinPlugin plugin;
    private final ConfigManager config;
    private final PackageManager packages;
    private final CoinService coinService;
    private final OfferAndPackageService offerService;
    private final GuiManager guiManager;
    private final PlayerPointsMigrator migrator;

    public CoinCommand(
            SoraCoinPlugin plugin,
            ConfigManager config,
            PackageManager packages,
            CoinService coinService,
            OfferAndPackageService offerService,
            GuiManager guiManager,
            PlayerPointsMigrator migrator
    ) {
        this.plugin = plugin;
        this.config = config;
        this.packages = packages;
        this.coinService = coinService;
        this.offerService = offerService;
        this.guiManager = guiManager;
        this.migrator = migrator;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (sender instanceof Player && !sender.hasPermission("soracoin.use")) {
            sender.sendMessage(TextUtil.color(config.msg("no-permission")));
            return true;
        }

        if (args.length == 0) {
            if (sender instanceof Player player) {
                guiManager.openMainMenu(player);
            } else {
                sendHelp(sender);
            }
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "help" -> sendHelp(sender);
            case "me" -> handleLook(sender, args, true);
            case "look" -> handleLook(sender, args, false);
            case "pay" -> handlePay(sender, args);
            case "top", "lead" -> handleTop(sender, args);
            case "history" -> handleHistory(sender, args);
            case "give" -> handleGive(sender, args);
            case "giveall" -> handleGiveAll(sender, args);
            case "givepack" -> handleGivePack(sender, args);
            case "manage" -> handleManage(sender, args);
            case "take" -> handleTake(sender, args);
            case "set" -> handleSet(sender, args, false);
            case "reset" -> handleSet(sender, args, true);
            case "broadcast" -> handleBroadcast(sender, args);
            case "admin" -> handleAdmin(sender, args);
            case "version" -> {
                if (!sender.hasPermission("soracoin.admin.reload")) {
                    sender.sendMessage(TextUtil.color(config.msg("no-permission")));
                    return true;
                }
                sender.sendMessage(TextUtil.color(
                        config.prefix() + "&eSoraCoin v" + plugin.getPluginMeta().getVersion()
                ));
            }
            default -> sendHelp(sender);
        }
        return true;
    }

    private void sendHelp(CommandSender sender) {
        sender.sendMessage(TextUtil.color("&6&l=== HƯỚNG DẪN SORA COIN (/coin) ==="));
        if (sender.hasPermission("soracoin.use")) {
            sender.sendMessage(TextUtil.color("&e/coin &7- Mở Ví Sora Coin (GUI)"));
            sender.sendMessage(TextUtil.color("&e/coin me &7- Xem số dư hiện tại"));
        }
        if (sender.hasPermission("soracoin.pay")) {
            sender.sendMessage(TextUtil.color("&e/coin pay <tên> <số> &7- Chuyển Sora Coin"));
        }
        if (sender.hasPermission("soracoin.top")) {
            sender.sendMessage(TextUtil.color("&e/coin top [nap] &7- Xem bảng xếp hạng Coin / Top Nạp"));
        }
        if (sender.hasPermission("soracoin.history")) {
            sender.sendMessage(TextUtil.color("&e/coin history [nap|tieu] &7- Xem lịch sử nạp/tiêu"));
        }
        if (sender.hasPermission("soracoin.look.others")) {
            sender.sendMessage(TextUtil.color("&b/coin look <tên> &7- Xem số dư người chơi khác"));
        }
        if (sender.hasPermission("soracoin.admin.log")) {
            sender.sendMessage(TextUtil.color("&b/coin admin log <tên> [nap|tieu] &7- Tra cứu lịch sử giao dịch"));
        }
        if (sender.hasPermission("soracoin.admin.manage")) {
            sender.sendMessage(TextUtil.color("&c/coin manage [tên] &7- Mở GUI quản lý người chơi & cấp gói ưu đãi"));
            sender.sendMessage(TextUtil.color("&c/coin givepack <tên> <pack_id|offer> &7- Cấp gói nạp / thẻ ngày / ưu đãi riêng"));
            sender.sendMessage(TextUtil.color("&c/coin admin offer <tên> [offer_id] &7- Thả thính ưu đãi riêng (12-24h)"));
        }
        if (sender.hasPermission("soracoin.admin.give")) {
            sender.sendMessage(TextUtil.color("&c/coin give <tên> <số> [--deposit] [--silent] [--reason \"...\"]"));
            sender.sendMessage(TextUtil.color("&c/coin giveall <số> [--deposit] [--silent] [--reason \"...\"]"));
        }
        if (sender.hasPermission("soracoin.admin.take")) {
            sender.sendMessage(TextUtil.color("&c/coin take <tên> <số> [--spend] [--silent] [--reason \"...\"]"));
        }
        if (sender.hasPermission("soracoin.admin.set")) {
            sender.sendMessage(TextUtil.color("&c/coin set <tên> <số> &8| &c/coin reset <tên>"));
        }
        if (sender.hasPermission("soracoin.admin.migrate")) {
            sender.sendMessage(TextUtil.color("&c/coin admin migrate playerpoints [--as-deposit] &7- Chuyển dữ liệu PlayerPoints"));
        }
        if (sender.hasPermission("soracoin.admin.reload")) {
            sender.sendMessage(TextUtil.color("&c/coin admin reload &7- Tải lại cấu hình"));
        }
    }

    private void handleLook(CommandSender sender, String[] args, boolean selfOnly) {
        if (selfOnly || args.length < 2) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage(TextUtil.color(config.msg("player-only")));
                return;
            }
            coinService.loadAccountAsync(player.getUniqueId(), player.getName())
                    .thenAccept(acc -> runSync(() -> sendIfOnline(player, config.msg("balance-self")
                            .replace("%balance%", TextUtil.formatNumber(acc.balance()))
                            .replace("%deposited%", TextUtil.formatNumber(acc.totalDeposited()))
                            .replace("%spent%", TextUtil.formatNumber(acc.totalSpent())))))
                    .exceptionally(ex -> handleAsyncError(player, "Lỗi xem số dư bản thân " + player.getName(), ex));
            return;
        }

        if (!sender.hasPermission("soracoin.look.others")) {
            sender.sendMessage(TextUtil.color(config.msg("no-permission")));
            return;
        }
        resolveTarget(args[1]).thenAccept(opt -> runSync(() -> {
            if (opt.isEmpty()) {
                sendSafe(sender, config.msg("player-not-found").replace("%player%", args[1]));
                return;
            }
            TargetIdentity t = opt.get();
            coinService.fetchAccountAsync(t.uuid(), t.name())
                    .thenAccept(acc -> runSync(() -> sendSafe(sender, config.msg("balance-other")
                            .replace("%player%", acc.username())
                            .replace("%balance%", TextUtil.formatNumber(acc.balance()))
                            .replace("%deposited%", TextUtil.formatNumber(acc.totalDeposited()))
                            .replace("%spent%", TextUtil.formatNumber(acc.totalSpent())))))
                    .exceptionally(ex -> handleAsyncError(sender, "Lỗi xem số dư người chơi " + t.name(), ex));
        })).exceptionally(ex -> handleAsyncError(sender, "Lỗi tìm người chơi " + args[1], ex));
    }

    private void handlePay(CommandSender sender, String[] args) {
        if (!sender.hasPermission("soracoin.pay")) {
            sender.sendMessage(TextUtil.color(config.msg("no-permission")));
            return;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage(TextUtil.color(config.msg("player-only")));
            return;
        }
        if (args.length < 3) {
            sender.sendMessage(TextUtil.color(config.prefix() + "&eCách dùng: &f/coin pay <tên_người_chơi> <số_lượng>"));
            return;
        }
        long amount = parsePositiveLong(args[2]);
        if (amount <= 0) {
            sender.sendMessage(TextUtil.color(config.msg("invalid-amount")));
            return;
        }
        if (amount < config.minPayAmount()) {
            sender.sendMessage(TextUtil.color(config.msg("pay-min").replace("%min%", TextUtil.formatNumber(config.minPayAmount()))));
            return;
        }

        resolveTarget(args[1]).thenAccept(opt -> runSync(() -> {
            if (opt.isEmpty()) {
                sendIfOnline(player, config.msg("player-not-found").replace("%player%", args[1]));
                return;
            }
            TargetIdentity target = opt.get();
            if (target.uuid().equals(player.getUniqueId())) {
                sendIfOnline(player, config.msg("pay-self"));
                return;
            }
            coinService.payAsync(player.getUniqueId(), player.getName(), target.uuid(), target.name(), amount)
                    .thenAccept(res -> runSync(() -> {
                        if (!res.success()) {
                            if ("not-enough-coin".equals(res.errorKey())) {
                                sendIfOnline(player, config.msg("not-enough-coin")
                                        .replace("%needed%", TextUtil.formatNumber(amount))
                                        .replace("%balance%", TextUtil.formatNumber(res.senderBalanceAfter())));
                            } else {
                                sendIfOnline(player, config.msg(res.errorKey() != null ? res.errorKey() : "database-error"));
                            }
                            return;
                        }
                        sendIfOnline(player, config.msg("pay-sent")
                                .replace("%amount%", TextUtil.formatNumber(amount))
                                .replace("%target%", target.name())
                                .replace("%tax%", TextUtil.formatNumber(res.taxAmount()))
                                .replace("%balance%", TextUtil.formatNumber(res.senderBalanceAfter())));
                        Player onlineTarget = Bukkit.getPlayer(target.uuid());
                        if (onlineTarget != null) {
                            onlineTarget.sendMessage(TextUtil.color(config.msg("pay-received")
                                    .replace("%amount%", TextUtil.formatNumber(res.netAmount()))
                                    .replace("%sender%", player.getName())));
                        }
                    }))
                    .exceptionally(ex -> handleAsyncError(player, "Lỗi chuyển coin từ " + player.getName() + " sang " + target.name(), ex));
        })).exceptionally(ex -> handleAsyncError(player, "Lỗi tìm người nhận " + args[1], ex));
    }

    private void handleTop(CommandSender sender, String[] args) {
        if (!sender.hasPermission("soracoin.top")) {
            sender.sendMessage(TextUtil.color(config.msg("no-permission")));
            return;
        }
        boolean byDeposit = args.length >= 2 && (args[1].equalsIgnoreCase("nap") || args[1].equalsIgnoreCase("deposit"));
        if (sender instanceof Player player) {
            guiManager.openLeaderboard(player, byDeposit);
            return;
        }
        coinService.refreshLeaderboardsAsync()
                .thenRun(() -> runSync(() -> {
                    List<TopEntry> list = byDeposit ? coinService.getCachedTopDeposited() : coinService.getCachedTopBalance();
                    sender.sendMessage(TextUtil.color(byDeposit ? "&6&l=== TOP ĐẠI GIA NẠP ===" : "&e&l=== TOP SORA COIN ==="));
                    int limit = Math.min(10, list.size());
                    for (int i = 0; i < limit; i++) {
                        TopEntry e = list.get(i);
                        sender.sendMessage(TextUtil.color("&e#" + e.rank() + " &f" + e.username() + " &7- &a" + TextUtil.formatNumber(e.amount()) + " SC"));
                    }
                }))
                .exceptionally(ex -> handleAsyncError(sender, "Lỗi tải bảng xếp hạng", ex));
    }

    private void handleHistory(CommandSender sender, String[] args) {
        if (!sender.hasPermission("soracoin.history")) {
            sender.sendMessage(TextUtil.color(config.msg("no-permission")));
            return;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage(TextUtil.color(config.msg("player-only")));
            return;
        }
        boolean incoming = args.length < 2 || !args[1].equalsIgnoreCase("tieu");
        guiManager.openHistory(player, incoming, 1);
    }

    private void handleManage(CommandSender sender, String[] args) {
        if (!sender.hasPermission("soracoin.admin.manage")) {
            sender.sendMessage(TextUtil.color(config.msg("no-permission")));
            return;
        }
        if (!(sender instanceof Player admin)) {
            sender.sendMessage(TextUtil.color(config.msg("player-only")));
            return;
        }
        if (args.length < 2) {
            guiManager.openAdminPlayerList(admin, 1);
            return;
        }
        resolveTarget(args[1]).thenAccept(opt -> runSync(() -> {
            if (!admin.isOnline()) {
                return;
            }
            if (opt.isEmpty()) {
                admin.sendMessage(TextUtil.color(config.msg("player-not-found").replace("%player%", args[1])));
                return;
            }
            TargetIdentity t = opt.get();
            guiManager.openAdminPlayerDetail(admin, t.uuid(), t.name());
        })).exceptionally(ex -> handleAsyncError(admin, "Lỗi tìm người chơi để quản lý: " + args[1], ex));
    }

    private void handleGivePack(CommandSender sender, String[] args) {
        if (!sender.hasPermission("soracoin.admin.manage")) {
            sender.sendMessage(TextUtil.color(config.msg("no-permission")));
            return;
        }
        if (args.length < 3) {
            sender.sendMessage(TextUtil.color(config.prefix() + "&eCách dùng: &f/coin givepack <tên> <pack_id|offer>"));
            return;
        }
        String packId = args[2];
        resolveTarget(args[1]).thenAccept(opt -> runSync(() -> {
            if (opt.isEmpty()) {
                sendSafe(sender, config.msg("player-not-found").replace("%player%", args[1]));
                return;
            }
            TargetIdentity target = opt.get();
            if (packId.equalsIgnoreCase("offer") || packId.equalsIgnoreCase("uudai")) {
                offerService.getActiveOfferAsync(target.uuid()).thenAccept(offerOpt -> {
                    if (offerOpt.isEmpty()) {
                        runSync(() -> sendSafe(sender, config.msg("offer-none-other").replace("%player%", target.name())));
                        return;
                    }
                    PersonalOffer o = offerOpt.get();
                    offerService.grantPersonalOfferAsync(o.id(), target.uuid(), target.name(), sender.getName())
                            .thenAccept(outcome -> runSync(() -> {
                                if (!outcome.success()) {
                                    sendSafe(sender, config.msg(outcome.errorKey() != null ? outcome.errorKey() : "database-error"));
                                    return;
                                }
                                sendSafe(sender, config.msg("pack-grant-admin-ok")
                                        .replace("%player%", target.name())
                                        .replace("%pack%", outcome.packageName())
                                        .replace("%coin%", TextUtil.formatNumber(outcome.totalCoins())));
                            }))
                            .exceptionally(ex -> handleAsyncError(sender, "Lỗi cấp ưu đãi riêng cho " + target.name(), ex));
                }).exceptionally(ex -> handleAsyncError(sender, "Lỗi kiểm tra ưu đãi riêng của " + target.name(), ex));
                return;
            }

            TopUpPackage pkg = packages.getTopUpById(packId);
            if (pkg == null) {
                sendSafe(sender, config.msg("pack-not-found").replace("%pack%", packId));
                return;
            }
            offerService.grantTopUpPackageAsync(target.uuid(), target.name(), pkg, sender.getName())
                    .thenAccept(outcome -> runSync(() -> {
                        if (!outcome.success()) {
                            sendSafe(sender, config.msg(outcome.errorKey() != null ? outcome.errorKey() : "database-error"));
                            return;
                        }
                        sendSafe(sender, config.msg("pack-grant-admin-ok")
                                .replace("%player%", target.name())
                                .replace("%pack%", outcome.packageName())
                                .replace("%coin%", TextUtil.formatNumber(outcome.totalCoins())));
                    }))
                    .exceptionally(ex -> handleAsyncError(sender, "Lỗi cấp gói nạp " + packId + " cho " + target.name(), ex));
        })).exceptionally(ex -> handleAsyncError(sender, "Lỗi tìm người chơi " + args[1], ex));
    }

    private void handleGive(CommandSender sender, String[] args) {
        if (!sender.hasPermission("soracoin.admin.give")) {
            sender.sendMessage(TextUtil.color(config.msg("no-permission")));
            return;
        }
        if (args.length < 3) {
            sender.sendMessage(TextUtil.color(config.prefix() + "&eCách dùng: &f/coin give <tên> <số> [--deposit] [--silent] [--reason \"...\"]"));
            return;
        }
        long amount = parsePositiveLong(args[2]);
        if (amount <= 0) {
            sender.sendMessage(TextUtil.color(config.msg("invalid-amount")));
            return;
        }
        ParsedMutationFlags flags;
        try {
            flags = parseMutationFlags(args, 3);
        } catch (IllegalArgumentException ex) {
            sender.sendMessage(TextUtil.color(config.prefix() + "&c" + ex.getMessage()));
            return;
        }

        resolveTarget(args[1]).thenAccept(opt -> runSync(() -> {
            if (opt.isEmpty()) {
                sendSafe(sender, config.msg("player-not-found").replace("%player%", args[1]));
                return;
            }
            TargetIdentity target = opt.get();
            coinService.giveAsync(target.uuid(), target.name(), amount, flags.deposit(), sender.getName(), flags.reason())
                    .thenAccept(res -> runSync(() -> {
                        if (!res.success()) {
                            sendSafe(sender, config.msg(res.errorKey() != null ? res.errorKey() : "database-error"));
                            return;
                        }
                        String shownReason = TimeUtil.expandTimePlaceholders(
                                flags.reason().isBlank()
                                        ? (flags.deposit() ? config.defaultDepositReason() : config.defaultGiveReason())
                                        : flags.reason(),
                                System.currentTimeMillis(), config.zoneId()
                        );
                        sendSafe(sender, config.msg("admin-give")
                                .replace("%amount%", TextUtil.formatNumber(amount))
                                .replace("%player%", target.name())
                                .replace("%balance%", TextUtil.formatNumber(res.newBalance()))
                                .replace("%reason%", shownReason));
                        Player online = Bukkit.getPlayer(target.uuid());
                        if (online != null && !flags.silent()) {
                            online.sendMessage(TextUtil.color(config.msg("admin-give-target")
                                    .replace("%amount%", TextUtil.formatNumber(amount))
                                    .replace("%reason%", shownReason)));
                        }
                        Bukkit.getPluginManager().callEvent(new SoraCoinDepositEvent(
                                target.uuid(),
                                target.name(),
                                amount,
                                amount,
                                0L,
                                "",
                                "",
                                sender.getName(),
                                "GIVE",
                                flags.deposit(),
                                flags.silent()
                        ));
                    }))
                    .exceptionally(ex -> handleAsyncError(sender, "Lỗi cộng coin cho " + target.name(), ex));
        })).exceptionally(ex -> handleAsyncError(sender, "Lỗi tìm người chơi " + args[1], ex));
    }

    private void handleGiveAll(CommandSender sender, String[] args) {
        if (!sender.hasPermission("soracoin.admin.give")) {
            sender.sendMessage(TextUtil.color(config.msg("no-permission")));
            return;
        }
        if (args.length < 2) {
            sender.sendMessage(TextUtil.color(config.prefix() + "&eCách dùng: &f/coin giveall <số> [--deposit] [--silent] [--reason \"...\"]"));
            return;
        }
        long amount = parsePositiveLong(args[1]);
        if (amount <= 0) {
            sender.sendMessage(TextUtil.color(config.msg("invalid-amount")));
            return;
        }
        ParsedMutationFlags flags;
        try {
            flags = parseMutationFlags(args, 2);
        } catch (IllegalArgumentException ex) {
            sender.sendMessage(TextUtil.color(config.prefix() + "&c" + ex.getMessage()));
            return;
        }
        String shownReason = TimeUtil.expandTimePlaceholders(
                flags.reason().isBlank()
                        ? (flags.deposit() ? config.defaultDepositReason() : config.defaultGiveReason())
                        : flags.reason(),
                System.currentTimeMillis(), config.zoneId()
        );
        List<Player> onlinePlayers = new ArrayList<>(Bukkit.getOnlinePlayers());
        List<CompletableFuture<Boolean>> futures = new ArrayList<>(onlinePlayers.size());
        // Intentionally does not fire per-player SoraCoinDepositEvent to avoid server-wide buff/broadcast spam
        for (Player p : onlinePlayers) {
            CompletableFuture<Boolean> f = coinService.giveAsync(p.getUniqueId(), p.getName(), amount, flags.deposit(), sender.getName(), flags.reason())
                    .thenApply(res -> {
                        if (res.success()) {
                            if (!flags.silent()) {
                                runSync(() -> sendIfOnline(p, config.msg("admin-give-target")
                                        .replace("%amount%", TextUtil.formatNumber(amount))
                                        .replace("%reason%", shownReason)));
                            }
                            return true;
                        }
                        return false;
                    })
                    .exceptionally(ex -> {
                        plugin.getLogger().log(Level.SEVERE, "[SoraCoin] Lỗi giveall cho " + p.getName(), ex);
                        return false;
                    });
            futures.add(f);
        }
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                .thenRun(() -> {
                    long okCount = futures.stream().filter(f -> Boolean.TRUE.equals(f.join())).count();
                    runSync(() -> sendSafe(sender, config.msg("admin-giveall")
                            .replace("%amount%", TextUtil.formatNumber(amount))
                            .replace("%count%", String.valueOf(okCount))));
                })
                .exceptionally(ex -> handleAsyncError(sender, "Lỗi tổng hợp kết quả giveall", ex));
    }

    private void handleTake(CommandSender sender, String[] args) {
        if (!sender.hasPermission("soracoin.admin.take")) {
            sender.sendMessage(TextUtil.color(config.msg("no-permission")));
            return;
        }
        if (args.length < 3) {
            sender.sendMessage(TextUtil.color(config.prefix() + "&eCách dùng: &f/coin take <tên> <số> [--spend] [--silent] [--reason \"...\"]"));
            return;
        }
        long amount = parsePositiveLong(args[2]);
        if (amount <= 0) {
            sender.sendMessage(TextUtil.color(config.msg("invalid-amount")));
            return;
        }
        ParsedMutationFlags flags;
        try {
            flags = parseMutationFlags(args, 3);
        } catch (IllegalArgumentException ex) {
            sender.sendMessage(TextUtil.color(config.prefix() + "&c" + ex.getMessage()));
            return;
        }
        TransactionType type = flags.spend() ? TransactionType.SPEND : TransactionType.ADMIN_TAKE;

        resolveTarget(args[1]).thenAccept(opt -> runSync(() -> {
            if (opt.isEmpty()) {
                sendSafe(sender, config.msg("player-not-found").replace("%player%", args[1]));
                return;
            }
            TargetIdentity target = opt.get();
            coinService.takeAsync(target.uuid(), target.name(), amount, type, sender.getName(), flags.reason())
                    .thenAccept(res -> runSync(() -> {
                        if (!res.success()) {
                            if ("not-enough-coin".equals(res.errorKey())) {
                                sendSafe(sender, config.msg("not-enough-coin")
                                        .replace("%needed%", TextUtil.formatNumber(amount))
                                        .replace("%balance%", TextUtil.formatNumber(res.newBalance())));
                            } else {
                                sendSafe(sender, config.msg(res.errorKey() != null ? res.errorKey() : "database-error"));
                            }
                            return;
                        }
                        String shownReason = TimeUtil.expandTimePlaceholders(
                                flags.reason().isBlank() ? config.defaultTakeReason() : flags.reason(),
                                System.currentTimeMillis(), config.zoneId()
                        );
                        sendSafe(sender, config.msg("admin-take")
                                .replace("%amount%", TextUtil.formatNumber(amount))
                                .replace("%player%", target.name())
                                .replace("%balance%", TextUtil.formatNumber(res.newBalance()))
                                .replace("%reason%", shownReason));
                        Player online = Bukkit.getPlayer(target.uuid());
                        if (online != null && !flags.silent()) {
                            online.sendMessage(TextUtil.color(config.msg("admin-take-target")
                                    .replace("%amount%", TextUtil.formatNumber(amount))
                                    .replace("%reason%", shownReason)));
                        }
                    }))
                    .exceptionally(ex -> handleAsyncError(sender, "Lỗi trừ coin của " + target.name(), ex));
        })).exceptionally(ex -> handleAsyncError(sender, "Lỗi tìm người chơi " + args[1], ex));
    }

    private void handleSet(CommandSender sender, String[] args, boolean isReset) {
        if (!sender.hasPermission("soracoin.admin.set")) {
            sender.sendMessage(TextUtil.color(config.msg("no-permission")));
            return;
        }
        if (args.length < (isReset ? 2 : 3)) {
            sender.sendMessage(TextUtil.color(config.prefix()
                    + (isReset ? "&eCách dùng: &f/coin reset <tên>" : "&eCách dùng: &f/coin set <tên> <số>")));
            return;
        }
        long newBal = 0L;
        if (!isReset) {
            try {
                newBal = Long.parseLong(args[2]);
            } catch (NumberFormatException ex) {
                sender.sendMessage(TextUtil.color(config.msg("invalid-amount")));
                return;
            }
            if (newBal < 0) {
                sender.sendMessage(TextUtil.color(config.msg("invalid-amount")));
                return;
            }
            if (newBal > config.maxBalance()) {
                sender.sendMessage(TextUtil.color(config.msg("max-balance-exceeded")));
                return;
            }
        }
        final long targetBal = newBal;
        resolveTarget(args[1]).thenAccept(opt -> runSync(() -> {
            if (opt.isEmpty()) {
                sendSafe(sender, config.msg("player-not-found").replace("%player%", args[1]));
                return;
            }
            TargetIdentity target = opt.get();
            coinService.setAsync(target.uuid(), target.name(), targetBal, isReset, sender.getName())
                    .thenAccept(res -> runSync(() -> {
                        if (!res.success()) {
                            sendSafe(sender, config.msg("database-error"));
                            return;
                        }
                        sendSafe(sender, config.msg(isReset ? "admin-reset" : "admin-set")
                                .replace("%player%", target.name())
                                .replace("%balance%", TextUtil.formatNumber(res.newBalance())));
                    }))
                    .exceptionally(ex -> handleAsyncError(sender, "Lỗi đặt số dư cho " + target.name(), ex));
        })).exceptionally(ex -> handleAsyncError(sender, "Lỗi tìm người chơi " + args[1], ex));
    }

    private void handleBroadcast(CommandSender sender, String[] args) {
        if (!sender.hasPermission("soracoin.admin.broadcast")) {
            sender.sendMessage(TextUtil.color(config.msg("no-permission")));
            return;
        }
        if (args.length < 2) {
            sender.sendMessage(TextUtil.color(config.prefix() + "&eCách dùng: &f/coin broadcast <tên>"));
            return;
        }
        resolveTarget(args[1]).thenAccept(opt -> runSync(() -> {
            if (opt.isEmpty()) {
                sendSafe(sender, config.msg("player-not-found").replace("%player%", args[1]));
                return;
            }
            TargetIdentity target = opt.get();
            coinService.fetchAccountAsync(target.uuid(), target.name())
                    .thenAccept(acc -> runSync(() ->
                            Bukkit.broadcast(TextUtil.color(config.msg("broadcast-balance")
                                    .replace("%player%", acc.username())
                                    .replace("%balance%", TextUtil.formatNumber(acc.balance()))))))
                    .exceptionally(ex -> handleAsyncError(sender, "Lỗi broadcast số dư của " + target.name(), ex));
        })).exceptionally(ex -> handleAsyncError(sender, "Lỗi tìm người chơi " + args[1], ex));
    }

    private void handleAdmin(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(TextUtil.color(config.msg("no-permission")));
            return;
        }
        String sub = args[1].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "reload" -> {
                if (!sender.hasPermission("soracoin.admin.reload")) {
                    sender.sendMessage(TextUtil.color(config.msg("no-permission")));
                    return;
                }
                config.reload();
                packages.reload();
                plugin.rescheduleTasks();
                coinService.refreshLeaderboardsAsync()
                        .exceptionally(ex -> {
                            plugin.getLogger().log(Level.WARNING, "[SoraCoin] Lỗi làm mới bảng top sau khi reload", ex);
                            return null;
                        });
                sender.sendMessage(TextUtil.color(config.msg("reloaded")));
            }
            case "offer" -> {
                if (!sender.hasPermission("soracoin.admin.manage")) {
                    sender.sendMessage(TextUtil.color(config.msg("no-permission")));
                    return;
                }
                if (args.length < 3) {
                    sender.sendMessage(TextUtil.color(config.prefix() + "&eCách dùng: &f/coin admin offer <tên> [offer_id]"));
                    return;
                }
                FlashOfferTemplate tpl = (args.length >= 4)
                        ? packages.getFlashOfferById(args[3])
                        : packages.pickRandomFlashOffer();
                if (tpl == null) {
                    sender.sendMessage(TextUtil.color(config.prefix() + "&cKhông tìm thấy mẫu ưu đãi riêng phù hợp trong packages.yml."));
                    return;
                }
                resolveTarget(args[2]).thenAccept(opt -> runSync(() -> {
                    if (opt.isEmpty()) {
                        sendSafe(sender, config.msg("player-not-found").replace("%player%", args[2]));
                        return;
                    }
                    TargetIdentity target = opt.get();
                    offerService.dropOfferAsync(target.uuid(), target.name(), tpl)
                            .thenAccept(created -> runSync(() -> sendSafe(sender, config.msg("offer-admin-dropped")
                                    .replace("%player%", target.name())
                                    .replace("%title%", created.title())
                                    .replace("%vnd%", TextUtil.formatNumber(created.priceVnd()))
                                    .replace("%coin%", TextUtil.formatNumber(created.coinAmount())))))
                            .exceptionally(ex -> handleAsyncError(sender, "Lỗi thả thính ưu đãi cho " + target.name(), ex));
                })).exceptionally(ex -> handleAsyncError(sender, "Lỗi tìm người chơi " + args[2], ex));
            }
            case "migrate" -> {
                if (!sender.hasPermission("soracoin.admin.migrate")) {
                    sender.sendMessage(TextUtil.color(config.msg("no-permission")));
                    return;
                }
                if (args.length < 3 || !args[2].equalsIgnoreCase("playerpoints")) {
                    sender.sendMessage(TextUtil.color(config.prefix() + "&eCách dùng: &f/coin admin migrate playerpoints [--as-deposit]"));
                    return;
                }
                boolean asDeposit = args.length >= 4 && args[3].equalsIgnoreCase("--as-deposit");
                sender.sendMessage(TextUtil.color(config.msg("migrate-start")));
                migrator.migrateAsync(sender.getName(), asDeposit)
                        .thenAccept(res -> runSync(() -> {
                            if (!res.foundDatabase()) {
                                sendSafe(sender, config.msg("migrate-not-found"));
                            } else {
                                sendSafe(sender, config.msg("migrate-done")
                                        .replace("%imported%", String.valueOf(res.importedCount()))
                                        .replace("%total%", TextUtil.formatNumber(res.totalMigrated()))
                                        .replace("%skipped%", String.valueOf(res.skippedCount())));
                            }
                        }))
                        .exceptionally(ex -> handleAsyncError(sender, "Lỗi migrate dữ liệu PlayerPoints", ex));
            }
            case "log" -> {
                if (!sender.hasPermission("soracoin.admin.log")) {
                    sender.sendMessage(TextUtil.color(config.msg("no-permission")));
                    return;
                }
                if (args.length < 3) {
                    sender.sendMessage(TextUtil.color(config.prefix() + "&eCách dùng: &f/coin admin log <tên> [nap|tieu]"));
                    return;
                }
                boolean incoming = args.length < 4 || !args[3].equalsIgnoreCase("tieu");
                resolveTarget(args[2]).thenAccept(opt -> runSync(() -> {
                    if (opt.isEmpty()) {
                        sendSafe(sender, config.msg("player-not-found").replace("%player%", args[2]));
                        return;
                    }
                    TargetIdentity target = opt.get();
                    coinService.getHistoryPageAsync(target.uuid(), incoming, 1, 10)
                            .thenAccept(hp -> runSync(() -> {
                                sendSafe(sender, "&6&l=== " + (incoming ? "LỊCH SỬ NẠP: " : "LỊCH SỬ TIÊU: ") + target.name() + " ===");
                                if (hp.records().isEmpty()) {
                                    sendSafe(sender, "&7Không có giao dịch nào.");
                                    return;
                                }
                                for (TransactionRecord r : hp.records()) {
                                    String sign = incoming ? "&a+" : "&c-";
                                    sendSafe(sender, "&8[" + TimeUtil.formatDateTime(r.createdAtEpochMillis(), config.zoneId()) + "] "
                                            + sign + TextUtil.formatNumber(r.amount()) + " SC &7(" + r.reason() + " &8| Còn: "
                                            + TextUtil.formatNumber(r.balanceAfter()) + ")");
                                }
                            }))
                            .exceptionally(ex -> handleAsyncError(sender, "Lỗi đọc lịch sử giao dịch của " + target.name(), ex));
                })).exceptionally(ex -> handleAsyncError(sender, "Lỗi tìm người chơi " + args[2], ex));
            }
            default -> sender.sendMessage(TextUtil.color(config.msg("no-permission")));
        }
    }

    // --- Layer 2 Strict Permission-Filtered Tab Completer ---

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (sender instanceof Player && !sender.hasPermission("soracoin.use")) {
            return Collections.emptyList();
        }

        if (args.length == 1) {
            List<String> subs = new ArrayList<>();
            if (sender.hasPermission("soracoin.use")) {
                subs.add("me");
                subs.add("help");
            }
            if (sender.hasPermission("soracoin.pay")) subs.add("pay");
            if (sender.hasPermission("soracoin.top")) subs.add("top");
            if (sender.hasPermission("soracoin.history")) subs.add("history");
            if (sender.hasPermission("soracoin.look.others")) subs.add("look");
            if (sender.hasPermission("soracoin.admin.manage")) {
                subs.add("manage");
                subs.add("givepack");
            }
            if (sender.hasPermission("soracoin.admin.give")) {
                subs.add("give");
                subs.add("giveall");
            }
            if (sender.hasPermission("soracoin.admin.take")) subs.add("take");
            if (sender.hasPermission("soracoin.admin.set")) {
                subs.add("set");
                subs.add("reset");
            }
            if (sender.hasPermission("soracoin.admin.broadcast")) subs.add("broadcast");
            if (sender.hasPermission("soracoin.admin.log")
                    || sender.hasPermission("soracoin.admin.manage")
                    || sender.hasPermission("soracoin.admin.migrate")
                    || sender.hasPermission("soracoin.admin.reload")) {
                subs.add("admin");
            }
            if (sender.hasPermission("soracoin.admin.reload")) {
                subs.add("version");
            }
            return filterPrefix(subs, args[0]);
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2) {
            return switch (sub) {
                case "pay" -> sender.hasPermission("soracoin.pay") ? onlineNames(args[1]) : Collections.emptyList();
                case "look" -> sender.hasPermission("soracoin.look.others") ? onlineNames(args[1]) : Collections.emptyList();
                case "manage", "givepack" -> sender.hasPermission("soracoin.admin.manage") ? onlineNames(args[1]) : Collections.emptyList();
                case "give" -> sender.hasPermission("soracoin.admin.give") ? onlineNames(args[1]) : Collections.emptyList();
                case "take" -> sender.hasPermission("soracoin.admin.take") ? onlineNames(args[1]) : Collections.emptyList();
                case "set", "reset" -> sender.hasPermission("soracoin.admin.set") ? onlineNames(args[1]) : Collections.emptyList();
                case "broadcast" -> sender.hasPermission("soracoin.admin.broadcast") ? onlineNames(args[1]) : Collections.emptyList();
                case "top", "lead" -> sender.hasPermission("soracoin.top") ? filterPrefix(List.of("coin", "nap"), args[1]) : Collections.emptyList();
                case "history" -> sender.hasPermission("soracoin.history") ? filterPrefix(List.of("nap", "tieu"), args[1]) : Collections.emptyList();
                case "admin" -> {
                    List<String> adminSubs = new ArrayList<>();
                    if (sender.hasPermission("soracoin.admin.log")) adminSubs.add("log");
                    if (sender.hasPermission("soracoin.admin.manage")) adminSubs.add("offer");
                    if (sender.hasPermission("soracoin.admin.migrate")) adminSubs.add("migrate");
                    if (sender.hasPermission("soracoin.admin.reload")) adminSubs.add("reload");
                    yield filterPrefix(adminSubs, args[1]);
                }
                default -> Collections.emptyList();
            };
        }

        if (args.length == 3) {
            if (sub.equals("givepack") && sender.hasPermission("soracoin.admin.manage")) {
                List<String> packIds = new ArrayList<>();
                packIds.add("offer");
                for (TopUpPackage pkg : packages.topUpPackages()) {
                    packIds.add(pkg.id());
                }
                return filterPrefix(packIds, args[2]);
            }
            if (sub.equals("admin")) {
                if (args[1].equalsIgnoreCase("migrate") && sender.hasPermission("soracoin.admin.migrate")) {
                    return filterPrefix(List.of("playerpoints"), args[2]);
                }
                if (args[1].equalsIgnoreCase("log") && sender.hasPermission("soracoin.admin.log")) {
                    return onlineNames(args[2]);
                }
                if (args[1].equalsIgnoreCase("offer") && sender.hasPermission("soracoin.admin.manage")) {
                    return onlineNames(args[2]);
                }
            }
        }

        if (args.length == 4 && sub.equals("admin") && args[1].equalsIgnoreCase("offer")
                && sender.hasPermission("soracoin.admin.manage")) {
            List<String> offerIds = new ArrayList<>();
            for (FlashOfferTemplate tpl : packages.flashOffers()) {
                offerIds.add(tpl.id());
            }
            return filterPrefix(offerIds, args[3]);
        }

        if (args.length >= 2 && args[args.length - 2].equalsIgnoreCase("--reason")) {
            return Collections.emptyList();
        }

        if (args.length >= 4 && sub.equals("give") && sender.hasPermission("soracoin.admin.give")) {
            return filterPrefix(List.of("--deposit", "--silent", "--reason"), args[args.length - 1]);
        }

        if (args.length >= 3 && sub.equals("giveall") && sender.hasPermission("soracoin.admin.give")) {
            return filterPrefix(List.of("--deposit", "--silent", "--reason"), args[args.length - 1]);
        }

        if (args.length >= 4 && sub.equals("take") && sender.hasPermission("soracoin.admin.take")) {
            return filterPrefix(List.of("--spend", "--silent", "--reason"), args[args.length - 1]);
        }

        return Collections.emptyList();
    }

    // --- Helpers ---

    private CompletableFuture<Optional<TargetIdentity>> resolveTarget(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return CompletableFuture.completedFuture(Optional.of(new TargetIdentity(online.getUniqueId(), online.getName())));
        }
        OfflinePlayer cachedOffline = Bukkit.getOfflinePlayerIfCached(name);
        final TargetIdentity cachedFallback = (cachedOffline != null)
                ? new TargetIdentity(cachedOffline.getUniqueId(), cachedOffline.getName() != null ? cachedOffline.getName() : name)
                : null;
        return coinService.findAccountByNameAsync(name).thenApply(opt -> {
            if (opt.isPresent()) {
                AccountData a = opt.get();
                return Optional.of(new TargetIdentity(a.uuid(), a.username()));
            }
            return Optional.ofNullable(cachedFallback);
        });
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

    private Void handleAsyncError(CommandSender sender, String context, Throwable ex) {
        plugin.getLogger().log(Level.SEVERE, "[SoraCoin] " + context, ex);
        runSync(() -> sendSafe(sender, config.msg("database-error")));
        return null;
    }

    private static void sendSafe(CommandSender sender, String coloredMsg) {
        if (sender instanceof Player player) {
            sendIfOnline(player, coloredMsg);
        } else {
            sender.sendMessage(TextUtil.color(coloredMsg));
        }
    }

    private static void sendIfOnline(Player player, String coloredMsg) {
        if (player.isOnline()) {
            player.sendMessage(TextUtil.color(coloredMsg));
        }
    }

    private static long parsePositiveLong(String raw) {
        try {
            long val = Long.parseLong(raw);
            return val > 0 ? val : -1L;
        } catch (NumberFormatException ex) {
            return -1L;
        }
    }

    public static List<String> tokenizeQuoted(String[] args, int startIdx) {
        List<String> out = new ArrayList<>();
        StringBuilder current = null;
        for (int i = startIdx; i < args.length; i++) {
            String tok = args[i];
            if (current != null) {
                if (tok.endsWith("\"")) {
                    current.append(' ').append(tok, 0, tok.length() - 1);
                    out.add(current.toString());
                    current = null;
                } else {
                    current.append(' ').append(tok);
                }
            } else if (tok.startsWith("\"")) {
                if (tok.length() >= 2 && tok.endsWith("\"")) {
                    out.add(tok.substring(1, tok.length() - 1));
                } else {
                    current = new StringBuilder(tok.substring(1));
                }
            } else {
                out.add(tok);
            }
        }
        if (current != null) {
            out.add(current.toString());
        }
        return out;
    }

    public static ParsedMutationFlags parseMutationFlags(String[] args, int startIdx) {
        List<String> tokens = tokenizeQuoted(args, startIdx);
        boolean deposit = false;
        boolean spend = false;
        boolean silent = false;
        List<String> reasonParts = new ArrayList<>();

        for (int i = 0; i < tokens.size(); i++) {
            String tok = tokens.get(i);
            if (tok.equalsIgnoreCase("--deposit")) {
                deposit = true;
            } else if (tok.equalsIgnoreCase("--spend")) {
                spend = true;
            } else if (tok.equalsIgnoreCase("--silent") || tok.equalsIgnoreCase("--nobroadcast")) {
                silent = true;
            } else if (tok.equalsIgnoreCase("--reason")) {
                if (i + 1 >= tokens.size() || tokens.get(i + 1).startsWith("--")) {
                    throw new IllegalArgumentException("Thiếu nội dung sau --reason (ví dụ: --reason \"Thưởng sự kiện\").");
                }
                reasonParts.add(tokens.get(++i));
            } else if (tok.startsWith("--")) {
                throw new IllegalArgumentException("Cờ không hợp lệ: " + tok);
            } else {
                reasonParts.add(tok);
            }
        }
        return new ParsedMutationFlags(deposit, spend, silent, String.join(" ", reasonParts).trim());
    }

    private static List<String> onlineNames(String prefix) {
        List<String> names = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            names.add(p.getName());
        }
        return filterPrefix(names, prefix);
    }

    private static List<String> filterPrefix(List<String> candidates, String input) {
        String lower = input.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String c : candidates) {
            if (c.toLowerCase(Locale.ROOT).startsWith(lower)) {
                out.add(c);
            }
        }
        return out;
    }

    private record TargetIdentity(UUID uuid, String name) {
    }

    public record ParsedMutationFlags(boolean deposit, boolean spend, boolean silent, String reason) {
    }
}
