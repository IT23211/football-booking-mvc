package com.example.football.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.math.BigDecimal;

@Getter
@AllArgsConstructor
public class RevenueFieldRow {
    private final String fieldName;
    private final String fieldCode;
    private final long completedOrders;
    private final BigDecimal completedHours;
    private final BigDecimal allocatedNetRevenue;
}
