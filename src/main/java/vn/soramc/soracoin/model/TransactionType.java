package vn.soramc.soracoin.model;

public enum TransactionType {
    DEPOSIT(true),
    ADMIN_GIVE(true),
    CODE_DEPOSIT(true),
    CODE_BONUS(true),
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
        try {
            return TransactionType.valueOf(value.toUpperCase());
        } catch (IllegalArgumentException ex) {
            return SPEND;
        }
    }
}
