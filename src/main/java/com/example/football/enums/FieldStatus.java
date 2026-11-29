package com.example.football.enums;

import lombok.Getter;

@Getter
public enum FieldStatus {
    ACTIVE("Đang hoạt động", "bg-success"),
    INACTIVE("Ngừng khai thác", "bg-secondary");

    private final String displayName;
    private final String badgeClass;

    FieldStatus(String displayName, String badgeClass) {
        this.displayName = displayName;
        this.badgeClass = badgeClass;
    }
}
