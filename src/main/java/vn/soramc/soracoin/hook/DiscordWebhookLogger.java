package vn.soramc.soracoin.hook;

import vn.soramc.soracoin.SoraCoinPlugin;
import vn.soramc.soracoin.config.ConfigManager;
import vn.soramc.soracoin.util.TimeUtil;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

public final class DiscordWebhookLogger {
    private static final int MAX_TITLE_LEN = 256;
    private static final int MAX_DESC_LEN = 4096;
    private static final int MAX_FOOTER_LEN = 2048;

    private final SoraCoinPlugin plugin;
    private final ConfigManager config;
    private final HttpClient httpClient;

    public DiscordWebhookLogger(SoraCoinPlugin plugin, ConfigManager config) {
        this.plugin = plugin;
        this.config = config;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    public void close() {
        httpClient.shutdownNow();
    }

    public void send(String title, String description, int colorDecimal) {
        if (!config.webhookEnabled()) {
            return;
        }
        String url = config.webhookUrl();
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException ex) {
            plugin.getLogger().warning("Invalid Discord webhook URL configured.");
            return;
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
            return;
        }
        int port = uri.getPort();
        if (port != -1 && port != 443) {
            plugin.getLogger().warning("Rejected Discord webhook with non-standard port: " + port);
            return;
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if (!host.equals("discord.com") && !host.equals("discordapp.com")
                && !host.endsWith(".discord.com") && !host.endsWith(".discordapp.com")) {
            plugin.getLogger().warning("Rejected non-Discord webhook host: " + host);
            return;
        }
        String path = uri.getPath();
        if (path == null || !path.startsWith("/api/webhooks/")) {
            plugin.getLogger().warning("Rejected Discord webhook path (must start with /api/webhooks/).");
            return;
        }

        long now = System.currentTimeMillis();
        String offset = Instant.ofEpochMilli(now).atZone(config.zoneId()).getOffset().getId();
        String tzLabel = "Z".equals(offset) ? "UTC+0" : "UTC" + offset;
        String timestamp = TimeUtil.formatDateTime(now, config.zoneId()) + " (" + tzLabel + ")";

        String safeTitle = truncate(title, MAX_TITLE_LEN);
        String safeDesc = truncate(description, MAX_DESC_LEN);
        String safeFooter = truncate("SoraCoin • " + timestamp, MAX_FOOTER_LEN);

        String payload = "{\"allowed_mentions\":{\"parse\":[]},\"embeds\":[{\"title\":\"" + escapeJson(safeTitle)
                + "\",\"description\":\"" + escapeJson(safeDesc)
                + "\",\"color\":" + colorDecimal
                + ",\"footer\":{\"text\":\"" + escapeJson(safeFooter) + "\"}}]}";

        HttpRequest request = HttpRequest.newBuilder()
                .uri(uri)
                .timeout(Duration.ofSeconds(8))
                .header("Content-Type", "application/json")
                .header("User-Agent", "SoraCoin-Webhook/1.0")
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build();

        httpClient.sendAsync(request, HttpResponse.BodyHandlers.discarding())
                .thenAccept(res -> {
                    if (res != null && res.statusCode() >= 400) {
                        plugin.getLogger().warning("Discord webhook returned HTTP " + res.statusCode());
                    }
                })
                .exceptionally(ex -> {
                    plugin.getLogger().warning("Discord webhook send failed: " + ex.getMessage());
                    return null;
                });
    }

    private static String truncate(String input, int maxLen) {
        if (input == null) {
            return "";
        }
        if (input.length() <= maxLen) {
            return input;
        }
        return input.substring(0, Math.max(0, maxLen - 3)) + "...";
    }

    private static String escapeJson(String input) {
        if (input == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(input.length() + 16);
        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);
            switch (ch) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (ch < 0x20) {
                        sb.append(String.format("\\u%04x", (int) ch));
                    } else {
                        sb.append(ch);
                    }
                }
            }
        }
        return sb.toString();
    }
}
