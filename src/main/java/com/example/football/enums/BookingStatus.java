package com.example.football.enums;

import lombok.Getter;

@Getter
public enum BookingStatus {
    PENDING_PAYMENT("Giữ chỗ 10 phút - Chờ thanh toán", "bg-warning text-dark"),
    CONFIRMED("Đã xác nhận (Đã trả 100%)", "bg-success"),
    ARRIVED("Đã đến sân", "bg-info text-dark"),
    NO_SHOW_PENDING("Chờ xác nhận vắng mặt", "bg-warning text-dark"),
    COMPLETED("Hoàn thành ca đá", "bg-primary"),
    EXPIRED_UNPAID("Hết hạn giữ chỗ", "bg-secondary"),
    CANCELLED_NO_REFUND("Đã hủy (Không hoàn tiền)", "bg-danger"),
    CANCELLED_REFUND_PENDING("Đã hủy (Chờ hoàn tiền)", "bg-warning text-dark"),
    CANCELLED_REFUNDED("Đã hủy (Đã hoàn tiền)", "bg-danger"),
    NO_SHOW("Vắng mặt sau 20 phút", "bg-dark"),
    NO_SHOW_COMPLETE("Vắng mặt (đã hết giờ thuê)", "bg-secondary");

    private final String displayName;
    private final String badgeClass;

    BookingStatus(String displayName, String badgeClass) {
        this.displayName = displayName;
        this.badgeClass = badgeClass;
    }
}
