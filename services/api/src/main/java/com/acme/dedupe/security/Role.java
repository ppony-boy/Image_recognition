package com.acme.dedupe.security;

public enum Role {
    ADMIN,
    OPERATOR,
    REVIEWER;

    public String authority() {
        return "ROLE_" + name();
    }

    public String label() {
        return switch (this) {
            case ADMIN -> "管理员";
            case OPERATOR -> "运营人员";
            case REVIEWER -> "审核人员";
        };
    }
}
