package vn.soramc.soracoin;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vn.soramc.soracoin.model.CodeStatus;
import vn.soramc.soracoin.model.RedeemCode;
import vn.soramc.soracoin.model.TransactionType;
import vn.soramc.soracoin.service.RateLimitService;
import vn.soramc.soracoin.storage.SqliteStorageProvider;
import vn.soramc.soracoin.storage.StorageProvider;
import vn.soramc.soracoin.util.CodeGenerator;
import vn.soramc.soracoin.util.TimeUtil;

import java.nio.file.Path;
import java.time.ZoneId;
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
        assertFalse(TimeUtil.isTimeOfDayToken("--bonus"));

        assertThrows(IllegalArgumentException.class, () -> TimeUtil.parseExpiration("invalid-hsd", sample, VN_ZONE));
    }

    @Test
    void testCodeGeneratorUnambiguous() {
        String code = CodeGenerator.generate("SORA", 2, 4);
        assertTrue(code.startsWith("SORA-"));
        assertEquals(14, code.length());
        // Check generated random body (excluding prefix "SORA-") has no ambiguous chars (0, O, 1, I, L)
        String randomBody = code.substring("SORA-".length());
        assertFalse(randomBody.contains("0"));
        assertFalse(randomBody.contains("O"));
        assertFalse(randomBody.contains("1"));
        assertFalse(randomBody.contains("I"));
        assertFalse(randomBody.contains("L"));
        assertEquals(code, CodeGenerator.normalize("  " + code.toLowerCase() + " "));
    }

    @Test
    void testRateLimitLockoutAndPruning() {
        RateLimitService rl = new RateLimitService();
        UUID id = UUID.randomUUID();
        long now = 1_000_000L;

        assertFalse(rl.recordFailure(id, now, 3, 10, 15));
        assertFalse(rl.recordFailure(id, now + 1000, 3, 10, 15));
        assertTrue(rl.recordFailure(id, now + 2000, 3, 10, 15));
        assertTrue(rl.getRemainingLockoutSeconds(id, now + 3000) > 0);

        rl.pruneExpired(now + 20 * 60_000L, 10);
        assertEquals(0L, rl.getRemainingLockoutSeconds(id, now + 20 * 60_000L));

        rl.clear(id);
        assertEquals(0L, rl.getRemainingLockoutSeconds(id, now + 3000));
    }

    @Test
    void testSqliteAtomicEconomyAndSingleUseCode(@TempDir Path tempDir) throws Exception {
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

            // Atomic migration idempotency (second run must be ignored)
            UUID uMig = UUID.randomUUID();
            assertTrue(db.migrateAccountAtomic("PLAYERPOINTS_SQLITE", uMig, "MigUser", 75, false, "CONSOLE", "Migrate", 1_000_000, now));
            assertFalse(db.migrateAccountAtomic("PLAYERPOINTS_SQLITE", uMig, "MigUser", 75, false, "CONSOLE", "Migrate", 1_000_000, now));
            assertEquals(75, db.findAccountByUuid(uMig).orElseThrow().balance());

            // Deposit 100 SC
            var giveRes = db.give(u1, "PlayerOne", 100, true, TransactionType.DEPOSIT, "CONSOLE", "Nạp test", 1_000_000, now);
            assertTrue(giveRes.success());
            assertEquals(100, giveRes.newBalance());

            // Take 150 SC should fail atomically
            var failTake = db.take(u1, "PlayerOne", 150, TransactionType.SPEND, "SHOP", "Mua lỗi", now);
            assertFalse(failTake.success());
            assertEquals(100, failTake.newBalance());

            // Self-pay must be rejected at storage level
            var selfPay = db.pay(u1, "PlayerOne", u1, "PlayerOne", 10, 10, 0, "Chuyển", "Nhận", 1_000_000, now);
            assertFalse(selfPay.success());
            assertEquals("pay-self", selfPay.errorKey());

            // Pay 40 SC to u2
            var payRes = db.pay(u1, "PlayerOne", u2, "PlayerTwo", 40, 40, 0, "Chuyển", "Nhận", 1_000_000, now);
            assertTrue(payRes.success());
            assertEquals(60, payRes.senderBalanceAfter());
            assertEquals(40, payRes.receiverBalanceAfter());

            // Create 1-use code with no expiry
            RedeemCode code = new RedeemCode("SORA-TEST-CODE", 250, true, null, "CK 250k", "Admin", now, null, CodeStatus.ACTIVE, null, null, null);
            db.createCode(code);

            // First redeem succeeds
            var r1 = db.redeemCode("SORA-TEST-CODE", u2, "PlayerTwo", 1_000_000, now + 100, "Nhập code");
            assertEquals(StorageProvider.RedeemOutcome.SUCCESS, r1.outcome());
            assertEquals(290, r1.newBalance());

            // Second redeem by another player MUST fail (strictly 1 use)
            var r2 = db.redeemCode("SORA-TEST-CODE", u1, "PlayerOne", 1_000_000, now + 200, "Nhập code");
            assertEquals(StorageProvider.RedeemOutcome.ALREADY_USED, r2.outcome());

            // Expired code fails
            RedeemCode expCode = new RedeemCode("SORA-EXPD-CODE", 50, true, null, "Hết hạn", "Admin", now - 5000, now - 1000, CodeStatus.ACTIVE, null, null, null);
            db.createCode(expCode);
            var rExp = db.redeemCode("SORA-EXPD-CODE", u1, "PlayerOne", 1_000_000, now, "Nhập code");
            assertEquals(StorageProvider.RedeemOutcome.EXPIRED, rExp.outcome());

            // Deal purchase with max-per-player = 1
            var d1 = db.purchaseDeal("combo_1", u2, "PlayerTwo", 50, 1, 5, "Mua ưu đãi", now);
            assertEquals(StorageProvider.DealOutcome.SUCCESS, d1.outcome());
            assertEquals(240, d1.newBalance());

            var d2 = db.purchaseDeal("combo_1", u2, "PlayerTwo", 50, 1, 5, "Mua ưu đãi", now);
            assertEquals(StorageProvider.DealOutcome.PLAYER_LIMIT_REACHED, d2.outcome());
        } finally {
            db.close();
        }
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
