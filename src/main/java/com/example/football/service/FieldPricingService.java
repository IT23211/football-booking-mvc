package com.example.football.service;

import com.example.football.entity.FootballField;
import com.example.football.repository.HolidayDateRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;

@Service
@RequiredArgsConstructor
public class FieldPricingService {

    private final HolidayDateRepository holidayDateRepository;

    @Transactional(readOnly = true)
    public BigDecimal getPriceForDate(FootballField field, LocalDate date) {
        if (date != null && holidayDateRepository.existsByHolidayDate(date)) {
            return field.getHolidayPricePerSlot() != null
                    ? field.getHolidayPricePerSlot() : field.getBasePricePerSlot();
        }
        if (date != null && isWeekend(date)) {
            return field.getWeekendPricePerSlot() != null
                    ? field.getWeekendPricePerSlot() : field.getBasePricePerSlot();
        }
        return field.getBasePricePerSlot();
    }

    @Transactional(readOnly = true)
    public boolean isHoliday(LocalDate date) {
        return date != null && holidayDateRepository.existsByHolidayDate(date);
    }

    public boolean isWeekend(LocalDate date) {
        return date.getDayOfWeek() == DayOfWeek.SATURDAY
                || date.getDayOfWeek() == DayOfWeek.SUNDAY;
    }
}
