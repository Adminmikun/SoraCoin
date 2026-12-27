package vn.soramc.soracoin.util;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TimeUtil {
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DATETIME_FMT = DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy");
    private static final DateTimeFormatter VN_DATE_TIME_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final DateTimeFormatter CONFIG_DATETIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter ISO_DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final Pattern RELATIVE_PATTERN = Pattern.compile("^(\\d+)([mhdw])$", Pattern.CASE_INSENSITIVE);
    private static final Pattern TIME_ONLY_PATTERN = Pattern.compile("^([01]\\d|2[0-3]):[0-5]\\d$");

    private TimeUtil() {
    }

    public static boolean isTimeOfDayToken(String token) {
        return token != null && TIME_ONLY_PATTERN.matcher(token.trim()).matches();
    }

    public static String formatDate(long epochMillis, ZoneId zone) {
        return Instant.ofEpochMilli(epochMillis).atZone(zone).format(DATE_FMT);
    }

    public static String formatTime(long epochMillis, ZoneId zone) {
        return Instant.ofEpochMilli(epochMillis).atZone(zone).format(TIME_FMT);
    }

    public static String formatDateTime(long epochMillis, ZoneId zone) {
        return Instant.ofEpochMilli(epochMillis).atZone(zone).format(DATETIME_FMT);
    }

    public static String expandTimePlaceholders(String template, long epochMillis, ZoneId zone) {
        if (template == null) {
            return "";
        }
        return template
                .replace("{date}", formatDate(epochMillis, zone))
                .replace("{time}", formatTime(epochMillis, zone))
                .replace("{datetime}", formatDateTime(epochMillis, zone));
    }

    /**
     * Parses expiration arguments in UTC+7 (or configured ZoneId):
     * - "none" / "khong" / "vinhvien" -> null (no expiration)
     * - Relative: "30m", "24h", "7d", "2w"
     * - Date: "31/12/2026" or "2026-12-31" (expires at 23:59:59 of that day)
     * - DateTime: "31/12/2026 23:59" or "2026-12-31 23:59"
     */
    public static Long parseExpiration(String raw, long nowMillis, ZoneId zone) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim().toLowerCase(Locale.ROOT);
        if (trimmed.equals("none") || trimmed.equals("khong") || trimmed.equals("vinhvien")) {
            return null;
        }

        Matcher m = RELATIVE_PATTERN.matcher(trimmed);
        if (m.matches()) {
            try {
                long value = Long.parseLong(m.group(1));
                if (value <= 0) {
                    throw new IllegalArgumentException("Thời hạn phải lớn hơn 0.");
                }
                ZonedDateTime base = Instant.ofEpochMilli(nowMillis).atZone(zone);
                return switch (m.group(2).toLowerCase(Locale.ROOT)) {
                    case "m" -> base.plusMinutes(value).toInstant().toEpochMilli();
                    case "h" -> base.plusHours(value).toInstant().toEpochMilli();
                    case "d" -> base.plusDays(value).toInstant().toEpochMilli();
                    case "w" -> base.plusWeeks(value).toInstant().toEpochMilli();
                    default -> throw new IllegalArgumentException("Đơn vị thời gian không hợp lệ.");
                };
            } catch (NumberFormatException | DateTimeException | ArithmeticException ex) {
                throw new IllegalArgumentException("Thời hạn vượt quá giới hạn hợp lệ: " + raw, ex);
            }
        }

        String rawTrim = raw.trim();
        try {
            LocalDate date = LocalDate.parse(rawTrim, DATE_FMT);
            return date.atTime(23, 59, 59, 999_000_000).atZone(zone).toInstant().toEpochMilli();
        } catch (DateTimeParseException ignored) {
        }

        try {
            LocalDate date = LocalDate.parse(rawTrim, ISO_DATE_FMT);
            return date.atTime(23, 59, 59, 999_000_000).atZone(zone).toInstant().toEpochMilli();
        } catch (DateTimeParseException ignored) {
        }

        try {
            LocalDateTime dt = LocalDateTime.parse(rawTrim, VN_DATE_TIME_FMT);
            return dt.atZone(zone).toInstant().toEpochMilli();
        } catch (DateTimeParseException ignored) {
        }

        try {
            LocalDateTime dt = LocalDateTime.parse(rawTrim, CONFIG_DATETIME_FMT);
            return dt.atZone(zone).toInstant().toEpochMilli();
        } catch (DateTimeParseException ignored) {
        }

        throw new IllegalArgumentException("Định dạng HSD không hợp lệ! Dùng 30m, 24h, 7d, 31/12/2026 hoặc 31/12/2026 23:59.");
    }

    public static Long parseConfigDateTime(String raw, ZoneId zone) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            LocalDateTime dt = LocalDateTime.parse(raw.trim(), CONFIG_DATETIME_FMT);
            return dt.atZone(zone).toInstant().toEpochMilli();
        } catch (DateTimeParseException ex) {
            return null;
        }
    }
}
