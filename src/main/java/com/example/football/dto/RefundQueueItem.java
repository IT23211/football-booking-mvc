package com.example.football.dto;

import com.example.football.entity.PaymentTransaction;
import lombok.Getter;

import java.time.LocalDateTime;

@Getter
public class RefundQueueItem {
    private final PaymentTransaction transaction;
    private final LocalDateTime dueAt;
    private final boolean overdue;

    public RefundQueueItem(PaymentTransaction transaction, LocalDateTime dueAt, boolean overdue) {
        this.transaction = transaction;
        this.dueAt = dueAt;
        this.overdue = overdue;
    }
}
