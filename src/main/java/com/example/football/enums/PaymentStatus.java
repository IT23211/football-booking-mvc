package com.example.football.enums;

import lombok.Getter;

@Getter
public enum PaymentStatus {
    UNPAID("Chưa thanh toán (0%)", "bg-secondary"),
    PAID("Đã thanh toán 100%", "bg-success"),
    FORFEITED("Đã thu - Không hoàn", "bg-danger"),
    REFUND_PENDING("Chờ hoàn tiền", "bg-warning text-dark"),
    REFUNDED("Đã hoàn 100%", "bg-info text-dark");

    private final String displayName;
    private final String badgeClass;

    PaymentStatus(String displayName, String badgeClass) {
        this.displayName = displayName;
        this.badgeClass = badgeClass;
    }
}
