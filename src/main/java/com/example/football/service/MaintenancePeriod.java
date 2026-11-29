package com.example.football.service;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.LocalDate;

@Getter
@AllArgsConstructor
public class MaintenancePeriod {
    private final LocalDate startDate;
    private final LocalDate endDate;
    private final Long timeSlotId;
    private final String timeSlotName;
    private final String timeRange;
    private final String reason;
}
