package vn.soramc.soracoin.model;

import java.util.Locale;

public enum TransactionType {
    DEPOSIT(true),
    ADMIN_GIVE(true),
    PAY_RECEIVE(true),
    MIGRATE(true),

    SPEND(false),
    ADMIN_TAKE(false),
    PAY_SEND(false),
    DEAL_BUY(false),
    ADMIN_SET(false),
    ADMIN_RESET(false);

    private final boolean incoming;

    TransactionType(boolean incoming) {
        this.incoming = incoming;
    }

    public boolean isIncoming() {
        return incoming;
    }

    public static TransactionType fromString(String value) {
        if (value == null || value.isBlank()) {
            return SPEND;
        }
        try {
            return TransactionType.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return SPEND;
        }
    }
}
