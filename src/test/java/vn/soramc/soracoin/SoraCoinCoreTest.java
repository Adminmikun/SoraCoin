package vn.soramc.soracoin;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vn.soramc.soracoin.model.TopUpPackage;
import vn.soramc.soracoin.model.TransactionType;
import vn.soramc.soracoin.storage.SqliteStorageProvider;
import vn.soramc.soracoin.api.event.SoraCoinDepositEvent;
import vn.soramc.soracoin.command.CoinCommand;
import vn.soramc.soracoin.service.OfferAndPackageService;
import vn.soramc.soracoin.util.TimeUtil;

import java.nio.file.Path;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SoraCoinCoreTest {
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Test
    void testTimeUtilExpansionAndExpiration() {
        long sample = 1798349040000L; // 2026-12-27 12:24:00 UTC+7
        String expanded = TimeUtil.expandTimePlaceholders("Nạp ngày {date} ({time})", sample, VN_ZONE);
        assertEquals("Nạp ngày 27/12/2026 (12:24)", expanded);

        assertNull(TimeUtil.parseExpiration("none", sample, VN_ZONE));
        assertNull(TimeUtil.parseExpiration("khong", sample, VN_ZONE));

        Long plus7d = TimeUtil.parseExpiration("7d", sample, VN_ZONE);
        assertNotNull(plus7d);
        assertTrue(plus7d > sample);

        Long exactDate = TimeUtil.parseExpiration("31/12/2026", sample, VN_ZONE);
        assertNotNull(exactDate);
        assertTrue(exactDate > sample);

        Long exactDateTimeVn = TimeUtil.parseExpiration("31/12/2026 23:59", sample, VN_ZONE);
        assertNotNull(exactDateTimeVn);
        assertTrue(exactDateTimeVn > sample);

        assertTrue(TimeUtil.isTimeOfDayToken("23:59"));
        assertFalse(TimeUtil.isTimeOfDayToken("25:00"));
        assertFalse(TimeUtil.isTimeOfDayToken("--deposit"));

        assertThrows(IllegalArgumentException.class, () -> TimeUtil.parseExpiration("invalid-hsd", sample, VN_ZONE));
    }

    @Test
    void testSqliteAtomicEconomyOffersAndDailyCards(@TempDir Path tempDir) throws Exception {
        SqliteStorageProvider db = new SqliteStorageProvider(tempDir.resolve("test.db").toFile());
        try {
            db.init();
        } catch (Throwable ex) {
            if (isMissingNativeSqlite(ex)) {
                Assumptions.assumeTrue(false, "Skipping native SQLite test on Android Termux / non-glibc environment: " + ex.getMessage());
                return;
            }
            if (ex instanceof Exception e) {
                throw e;
            }
            throw new RuntimeException(ex);
        }
        try {
            UUID u1 = UUID.randomUUID();
            UUID u2 = UUID.randomUUID();
            long now = System.currentTimeMillis();

            // Atomic migration idempotency
            UUID uMig = UUID.randomUUID();
            assertTrue(db.migrateAccountAtomic("PLAYERPOINTS_SQLITE", uMig, "MigUser", 75, false, "CONSOLE", "Migrate", 1_000_000, now));
            assertFalse(db.migrateAccountAtomic("PLAYERPOINTS_SQLITE", uMig, "MigUser", 75, false, "CONSOLE", "Migrate", 1_000_000, now));
            assertEquals(75, db.findAccountByUuid(uMig).orElseThrow().balance());

            // Deposit 100 SC
            var giveRes = db.give(u1, "PlayerOne", 100, true, TransactionType.DEPOSIT, "CONSOLE", "Nạp test", 1_000_000, now);
            assertTrue(giveRes.success());
            assertEquals(100, giveRes.newBalance());

            // Self-pay rejected
            var selfPay = db.pay(u1, "PlayerOne", u1, "PlayerOne", 10, 10, 0, "Chuyển", "Nhận", 1_000_000, now);
            assertFalse(selfPay.success());
            assertEquals("pay-self", selfPay.errorKey());

            // Pay 40 SC to u2
            var payRes = db.pay(u1, "PlayerOne", u2, "PlayerTwo", 40, 40, 0, "Chuyển", "Nhận", 1_000_000, now);
            assertTrue(payRes.success());
            assertEquals(60, payRes.senderBalanceAfter());
            assertEquals(40, payRes.receiverBalanceAfter());

            // Personal Flash Offer: create -> claim once -> second claim MUST fail
            var offer = db.createPersonalOffer(u2, "PlayerTwo", "thinh_5k_12sc", "Ưu Đãi 5K -> 12 SC", 5000, 12, now, now + 12 * 3_600_000L);
            assertTrue(db.getActivePersonalOffer(u2, now + 1000).isPresent());
            var claim1 = db.claimPersonalOfferAtomic(offer.id(), u2, "PlayerTwo", "Admin", "Ưu đãi riêng", 1_000_000, now + 2000);
            assertTrue(claim1.success());
            assertEquals(52, claim1.newBalance());
            var claim2 = db.claimPersonalOfferAtomic(offer.id(), u2, "PlayerTwo", "Admin", "Ưu đãi riêng", 1_000_000, now + 3000);
            assertFalse(claim2.success());
            assertEquals("offer-already-claimed", claim2.errorKey());

            // Daily Login Card (Thẻ Premium 5 ngày x 70 SC = 350 SC): Day 1 instant + same day no-op + Day 2 auto claim
            var subRes = db.createSubscriptionAndClaimDay1Atomic(
                    u2, "PlayerTwo", "the_premium", "Gói Thẻ Premium", 250000,
                    List.of(70L, 70L, 70L, 70L, 70L), "2026-12-27", "Admin", "Thẻ Premium (Ngày 1/5)", 1_000_000, now + 4000
            );
            assertTrue(subRes.success());
            assertEquals(70, subRes.day1Coins());
            assertEquals(122, subRes.newBalance());

            assertTrue(db.claimDueSubscriptionsAtomic(u2, "PlayerTwo", "2026-12-27", 1_000_000, now + 5000).isEmpty());
            var day2 = db.claimDueSubscriptionsAtomic(u2, "PlayerTwo", "2026-12-28", 1_000_000, now + 86_400_000L);
            assertEquals(1, day2.size());
            assertEquals(2, day2.get(0).dayNumber());
            assertEquals(70, day2.get(0).coinsReceived());
            assertEquals(192, day2.get(0).newBalance());
        } finally {
            db.close();
        }
    }


    @Test
    void testMutationFlagsSilentAndReason() {
        var f1 = CoinCommand.parseMutationFlags(new String[]{"give", "Steve", "50", "--deposit", "--silent"}, 3);
        assertTrue(f1.deposit());
        assertTrue(f1.silent());
        assertEquals("", f1.reason());

        var f2 = CoinCommand.parseMutationFlags(new String[]{"give", "Steve", "50", "--nobroadcast", "--reason", "\"Đền", "bù", "lỗi\""}, 3);
        assertFalse(f2.deposit());
        assertTrue(f2.silent());
        assertEquals("Đền bù lỗi", f2.reason());

        assertThrows(IllegalArgumentException.class, () ->
                CoinCommand.parseMutationFlags(new String[]{"give", "Steve", "50", "--reason", "--silent"}, 3));
        assertThrows(IllegalArgumentException.class, () ->
                CoinCommand.parseMutationFlags(new String[]{"give", "Steve", "50", "--unknownflag"}, 3));
    }

    @Test
    void testTopUpPackageTotalCoinsSaturating() {
        TopUpPackage overflowPkg = new TopUpPackage(
                "test", 10, null, "Test", 1000L, 0L,
                java.util.Arrays.asList(Long.MAX_VALUE - 5L, 100L, null, -10L),
                List.of(), "", List.of()
        );
        assertEquals(Long.MAX_VALUE, overflowPkg.totalCoins());
    }

    @Test
    void testSanitizePlayerTokenJavaAndBedrock() {
        assertEquals("Steve_123", OfferAndPackageService.sanitizePlayerToken("Steve_123"));
        assertEquals(".BedrockPlayer", OfferAndPackageService.sanitizePlayerToken(".BedrockPlayer"));
        assertEquals("*Bedrock_User", OfferAndPackageService.sanitizePlayerToken("*Bedrock_User"));
        assertEquals("Player-One", OfferAndPackageService.sanitizePlayerToken("Player-One"));
        assertNull(OfferAndPackageService.sanitizePlayerToken("-leadingDash"));
        assertNull(OfferAndPackageService.sanitizePlayerToken("."));
        assertNull(OfferAndPackageService.sanitizePlayerToken("*"));
        assertNull(OfferAndPackageService.sanitizePlayerToken("Steve; op me"));
    }

    @Test
    void testDepositEventBroadcastHandover() {
        UUID u = UUID.randomUUID();
        SoraCoinDepositEvent ev = new SoraCoinDepositEvent(u, "Steve", 100L, 16L, 50000L, "the_tuan", "Gói Thẻ Tuần", "Admin", "PACKAGE", true, false);
        assertEquals(100L, ev.getCoinsAdded());
        assertEquals(16L, ev.getInstantCoins());
        assertEquals(50000L, ev.getPriceVnd());
        assertTrue(ev.isCountsAsDeposit());
        assertFalse(ev.isSilent());
        assertFalse(ev.isHandledByExternalBroadcast());
        ev.setHandledByExternalBroadcast(true);
        assertTrue(ev.isHandledByExternalBroadcast());
    }

    private static boolean isMissingNativeSqlite(Throwable ex) {
        Throwable cur = ex;
        while (cur != null) {
            String className = cur.getClass().getName();
            String msg = cur.getMessage() != null ? cur.getMessage() : "";
            if (cur instanceof UnsatisfiedLinkError
                    || cur instanceof ExceptionInInitializerError
                    || cur instanceof NoClassDefFoundError
                    || className.contains("NativeLibraryNotFoundException")
                    || msg.contains("No native library found")
                    || msg.contains("No suitable driver")) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }
}
