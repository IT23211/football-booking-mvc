package com.example.football.service;

import com.example.football.entity.FootballField;
import com.example.football.repository.HolidayDateRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class FieldPricingServiceTest {

    @Test
    void selectsHolidayPriceBeforeWeekendPrice() {
        HolidayDateRepository holidayRepository = mock(HolidayDateRepository.class);
        FieldPricingService pricingService = new FieldPricingService(holidayRepository);
        FootballField field = FootballField.builder()
                .basePricePerSlot(new BigDecimal("100000"))
                .weekendPricePerSlot(new BigDecimal("120000"))
                .holidayPricePerSlot(new BigDecimal("150000"))
                .build();
        LocalDate saturday = LocalDate.of(2026, 11, 28);
        when(holidayRepository.existsByHolidayDate(saturday)).thenReturn(true);

        assertEquals(new BigDecimal("150000"), pricingService.getPriceForDate(field, saturday));
    }

    @Test
    void appliesWeekendPriceOnNonHolidaySaturday() {
        HolidayDateRepository holidayRepository = mock(HolidayDateRepository.class);
        FieldPricingService pricingService = new FieldPricingService(holidayRepository);
        FootballField field = FootballField.builder()
                .basePricePerSlot(new BigDecimal("100000"))
                .weekendPricePerSlot(new BigDecimal("120000"))
                .holidayPricePerSlot(new BigDecimal("150000"))
                .build();
        LocalDate saturday = LocalDate.of(2026, 11, 28);
        when(holidayRepository.existsByHolidayDate(saturday)).thenReturn(false);

        assertEquals(new BigDecimal("120000"), pricingService.getPriceForDate(field, saturday));
    }
}
