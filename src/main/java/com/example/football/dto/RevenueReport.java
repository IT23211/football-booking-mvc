package com.example.football.dto;

import com.example.football.enums.ReportPeriod;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Getter
@RequiredArgsConstructor
public class RevenueReport {
    private final ReportPeriod period;
    private final LocalDate from;
    private final LocalDate to;
    private final LocalDateTime endExclusive;
    private final LocalDateTime asOf;
    private final String facilityName;
    private final Long selectedFieldId;
    private final String selectedFieldName;
    private final BigDecimal onlineRevenue;
    private final BigDecimal onsiteRevenue;
    private final BigDecimal decreaseAdjustments;
    private final BigDecimal externalRefunds;
    private final BigDecimal netRevenue;
    private final BigDecimal validOrderNetRevenue;
    private final BigDecimal unallocatedNetRevenue;
    private final BigDecimal pendingRefundLiability;
    private final BigDecimal previousValidOrderNetRevenue;
    private final BigDecimal changeAmount;
    private final BigDecimal changePercent;
    private final long completedOrders;
    private final BigDecimal completedHours;
    private final List<RevenueChartPoint> chartPoints;
    private final List<RevenueFieldRow> fieldRows;
    private final List<FinancialTransactionRow> transactions;

    public String getChangePercentDisplay() {
        return changePercent == null ? "—" : changePercent.toPlainString() + "%";
    }
}
