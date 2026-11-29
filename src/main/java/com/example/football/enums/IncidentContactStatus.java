package com.example.football.enums;

import lombok.Getter;

@Getter
public enum IncidentContactStatus {
    PENDING("Chưa liên hệ", "bg-secondary"),
    CONTACTED("Đã liên hệ", "bg-success"),
    NO_ANSWER("Chưa liên lạc được", "bg-warning text-dark"),
    ACKNOWLEDGED("Khách đã xác nhận", "bg-primary");

    private final String displayName;
    private final String badgeClass;

    IncidentContactStatus(String displayName, String badgeClass) {
        this.displayName = displayName;
        this.badgeClass = badgeClass;
    }
}
