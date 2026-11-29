package com.example.football.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@AllArgsConstructor
public class FinancialTransactionRow {
    private final LocalDateTime recordedAt;
    private final String recordCode;
    private final String providerTransactionCode;
    private final String originalRecordCode;
    private final String bookingCode;
    private final String facilityName;
    private final String fieldName;
    private final String transactionType;
    private final String paymentMethod;
    private final BigDecimal signedAmount;
    private final String allocationStatus;
    private final String recordedBy;
}
