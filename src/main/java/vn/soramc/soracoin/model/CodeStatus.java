package vn.soramc.soracoin.model;

public enum CodeStatus {
    ACTIVE,
    USED,
    REVOKED,
    EXPIRED;

    public static CodeStatus fromString(String value) {
        try {
            return CodeStatus.valueOf(value.toUpperCase());
        } catch (IllegalArgumentException ex) {
            return REVOKED;
        }
    }
}
