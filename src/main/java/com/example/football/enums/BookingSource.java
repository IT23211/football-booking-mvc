package com.example.football.enums;

import lombok.Getter;

@Getter
public enum BookingSource {
    ONLINE_CUSTOMER("Online", "bg-primary"),
    COUNTER_OWNER("Tại quầy", "bg-dark");

    private final String displayName;
    private final String badgeClass;

    BookingSource(String displayName, String badgeClass) {
        this.displayName = displayName;
        this.badgeClass = badgeClass;
    }
}

