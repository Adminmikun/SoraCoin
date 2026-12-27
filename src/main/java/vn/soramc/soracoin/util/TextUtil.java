package vn.soramc.soracoin.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

public final class TextUtil {
    private static final LegacyComponentSerializer SERIALIZER = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .useUnusualXRepeatedCharacterHexFormat()
            .build();

    private static final ThreadLocal<DecimalFormat> NUMBER_FMT = ThreadLocal.withInitial(() -> {
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(Locale.US);
        symbols.setGroupingSeparator(',');
        return new DecimalFormat("#,###", symbols);
    });

    private TextUtil() {
    }

    public static Component color(String input) {
        if (input == null || input.isEmpty()) {
            return Component.empty();
        }
        return SERIALIZER.deserialize(input);
    }

    public static Component guiText(String input) {
        return color(input).decoration(TextDecoration.ITALIC, false);
    }

    public static String stripColor(String input) {
        if (input == null) {
            return "";
        }
        return input.replaceAll("(?i)(?:&#[0-9A-F]{6}|[&§][0-9A-FK-ORX])", "");
    }

    public static String formatNumber(long amount) {
        return NUMBER_FMT.get().format(amount);
    }

    public static String formatShorthand(long amount) {
        long abs = Math.abs(amount);
        if (abs >= 1_000_000_000L) {
            return String.format(Locale.US, "%.1fB", amount / 1_000_000_000.0);
        }
        if (abs >= 1_000_000L) {
            return String.format(Locale.US, "%.1fM", amount / 1_000_000.0);
        }
        if (abs >= 1_000L) {
            return String.format(Locale.US, "%.1fK", amount / 1_000.0);
        }
        return Long.toString(amount);
    }
}
