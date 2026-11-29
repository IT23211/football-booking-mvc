package com.example.football.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.math.BigDecimal;

@Getter
@AllArgsConstructor
public class RevenueChartPoint {
    private final String label;
    private final BigDecimal netRevenue;
    private final int barPercent;
}
