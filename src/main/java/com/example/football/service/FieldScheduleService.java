package com.example.football.service;

import com.example.football.dto.FieldScheduleView;
import com.example.football.entity.Booking;
import com.example.football.entity.FieldMaintenanceLog;
import com.example.football.entity.FootballField;
import com.example.football.entity.OperatingHours;
import com.example.football.repository.BookingRepository;
import com.example.football.repository.FieldMaintenanceLogRepository;
import com.example.football.repository.FootballFieldRepository;
import com.example.football.repository.TimeSlotRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class FieldScheduleService {

    private final FootballFieldRepository fieldRepository;
    private final BookingRepository bookingRepository;
    private final FieldMaintenanceLogRepository maintenanceLogRepository;
    private final OperatingHoursService operatingHoursService;
    private final TimeSlotRepository timeSlotRepository;

    @Transactional(readOnly = true)
    public FieldScheduleView getSchedule(LocalDate date) {
        if (date == null) {
            throw new IllegalArgumentException("Vui lòng chọn ngày xem lịch.");
        }
        OperatingHours hours = operatingHoursService.getOperatingHours();
        List<FootballField> fields = fieldRepository.findByStatusOrderByIdAsc(
                com.example.football.enums.FieldStatus.ACTIVE);
        LocalDateTime now = LocalDateTime.now(PromotionService.VN_ZONE);
        Map<Long, List<Booking>> bookingsByField = bookingRepository
                .findActiveBookingsByDateWithDetails(date, now).stream()
                .collect(Collectors.groupingBy(booking -> booking.getField().getId()));
        Map<Long, List<FieldMaintenanceLog>> maintenanceByField = maintenanceLogRepository
                .findAllByDateWithDetails(date).stream()
                .collect(Collectors.groupingBy(log -> log.getField().getId()));
        List<com.example.football.entity.TimeSlot> activeSlots = timeSlotRepository.findByActiveTrueOrderByStartTimeAsc();

        List<LocalTime> markers = new ArrayList<>();
        for (LocalTime time = hours.getOpeningTime(); time.isBefore(hours.getClosingTime()); time = time.plusMinutes(30)) {
            markers.add(time);
        }
        List<FieldScheduleView.Row> rows = fields.stream()
                .map(field -> new FieldScheduleView.Row(field, createCells(
                        markers, bookingsByField.getOrDefault(field.getId(), List.of()),
                        maintenanceByField.getOrDefault(field.getId(), List.of()), activeSlots)))
                .toList();
        return new FieldScheduleView(hours.getOpeningTime(), hours.getClosingTime(), markers, rows);
    }

    private List<FieldScheduleView.Cell> createCells(List<LocalTime> markers,
                                                     List<Booking> bookings,
                                                     List<FieldMaintenanceLog> maintenanceLogs,
                                                     List<com.example.football.entity.TimeSlot> activeSlots) {
        List<FieldScheduleView.Cell> cells = new ArrayList<>(markers.size());
        for (LocalTime start : markers) {
            LocalTime end = start.plusMinutes(30);
            Booking booking = bookings.stream()
                    .filter(item -> overlaps(start, end, item.getEffectiveSlotStartTime(),
                            item.getEffectiveSlotEndTime()))
                    .findFirst().orElse(null);
            if (booking != null) {
                boolean pending = booking.getStatus() == com.example.football.enums.BookingStatus.PENDING_PAYMENT;
                cells.add(new FieldScheduleView.Cell(
                        pending ? "HOLD" : "BOOKED",
                        pending ? "Đang giữ chỗ" : "Đã đặt",
                        pending ? "bg-warning-subtle border-warning text-dark"
                                : "bg-success-subtle border-success text-dark",
                        booking.getBookingCode() + " • " + booking.getCustomerName()));
                continue;
            }

            FieldMaintenanceLog blocked = maintenanceLogs.stream()
                    .filter(log -> log.getTimeSlot() == null
                            || overlaps(start, end, log.getTimeSlot().getStartTime(),
                            log.getTimeSlot().getEndTime()))
                    .findFirst().orElse(null);
            if (blocked != null) {
                cells.add(new FieldScheduleView.Cell("BLOCKED", "Tạm khóa",
                        "bg-secondary-subtle border-secondary text-dark", blocked.getReason()));
            } else if (activeSlots.stream().noneMatch(slot ->
                    overlaps(start, end, slot.getStartTime(), slot.getEndTime()))) {
                cells.add(new FieldScheduleView.Cell("UNSCHEDULED", "—",
                        "bg-light border-light text-muted", "Chưa cấu hình ca hoạt động"));
            } else {
                cells.add(new FieldScheduleView.Cell("EMPTY", "Trống",
                        "bg-white border-light text-muted", "Khung giờ còn trống"));
            }
        }
        return cells;
    }

    private boolean overlaps(LocalTime firstStart, LocalTime firstEnd,
                             LocalTime secondStart, LocalTime secondEnd) {
        return firstStart.isBefore(secondEnd) && firstEnd.isAfter(secondStart);
    }
}
