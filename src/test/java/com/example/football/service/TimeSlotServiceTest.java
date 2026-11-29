package com.example.football.service;

import com.example.football.entity.OperatingHours;
import com.example.football.entity.TimeSlot;
import com.example.football.form.TimeSlotForm;
import com.example.football.repository.BookingRepository;
import com.example.football.repository.FieldMaintenanceLogRepository;
import com.example.football.repository.TimeSlotRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TimeSlotServiceTest {

    @Mock
    private TimeSlotRepository timeSlotRepository;
    @Mock
    private BookingRepository bookingRepository;
    @Mock
    private FieldMaintenanceLogRepository maintenanceLogRepository;
    @Mock
    private OperatingHoursService operatingHoursService;
    @InjectMocks
    private TimeSlotService timeSlotService;

    @Test
    void rejectsAnOverlappingSlot() {
        when(operatingHoursService.getOperatingHours()).thenReturn(defaultHours());
        when(timeSlotRepository.findOverlappingSlots(
                LocalTime.of(8, 0), LocalTime.of(9, 30), null))
                .thenReturn(List.of(TimeSlot.builder()
                        .startTime(LocalTime.of(7, 30)).endTime(LocalTime.of(9, 0)).build()));

        assertThrows(IllegalArgumentException.class, () -> timeSlotService.saveOrUpdateTimeSlot(
                form(LocalTime.of(8, 0), LocalTime.of(9, 30))));

        verify(timeSlotRepository, never()).save(any(TimeSlot.class));
    }

    @Test
    void rejectsDurationThatDoesNotMatchThirtyMinuteGrid() {
        assertThrows(IllegalArgumentException.class, () -> timeSlotService.saveOrUpdateTimeSlot(
                form(LocalTime.of(7, 0), LocalTime.of(8, 20))));

        verify(timeSlotRepository, never()).findOverlappingSlots(any(), any(), any());
    }

    @Test
    void synchronizesSlotNameWithSavedTimeRange() {
        when(operatingHoursService.getOperatingHours()).thenReturn(defaultHours());
        when(timeSlotRepository.findOverlappingSlots(any(), any(), isNull())).thenReturn(List.of());
        when(timeSlotRepository.save(any(TimeSlot.class))).thenAnswer(invocation -> invocation.getArgument(0));

        TimeSlot saved = timeSlotService.saveOrUpdateTimeSlot(
                form(LocalTime.of(7, 0), LocalTime.of(8, 30)));

        assertEquals("Ca 07:00 - 08:30", saved.getSlotName());
        assertTrue(saved.isActive());
    }

    private OperatingHours defaultHours() {
        return OperatingHours.builder().id(OperatingHours.SINGLETON_ID)
                .openingTime(LocalTime.of(7, 0)).closingTime(LocalTime.of(22, 0)).build();
    }

    private TimeSlotForm form(LocalTime start, LocalTime end) {
        return TimeSlotForm.builder().startTime(start).endTime(end).active(true).build();
    }
}
