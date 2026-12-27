package vn.soramc.soracoin.util;

import java.security.SecureRandom;
import java.util.Locale;

public final class CodeGenerator {
    // Unambiguous alphabet: excludes 0/O, 1/I/L for easy typing on Bedrock mobile keyboards
    private static final char[] ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();

    private CodeGenerator() {
    }

    public static String generate(String prefix, int segments, int segmentLength) {
        String cleanPrefix = (prefix == null || prefix.isBlank())
                ? "SORA"
                : prefix.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        int safeSegments = Math.max(1, Math.min(segments, 4));
        int safeLen = Math.max(3, Math.min(segmentLength, 8));

        StringBuilder sb = new StringBuilder(cleanPrefix);
        for (int s = 0; s < safeSegments; s++) {
            sb.append('-');
            for (int i = 0; i < safeLen; i++) {
                sb.append(ALPHABET[RANDOM.nextInt(ALPHABET.length)]);
            }
        }
        return sb.toString();
    }

    public static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().toUpperCase(Locale.ROOT);
    }
}
