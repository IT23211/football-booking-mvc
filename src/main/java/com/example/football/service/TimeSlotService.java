package com.example.football.service;

import com.example.football.entity.TimeSlot;
import com.example.football.entity.Booking;
import com.example.football.form.TimeSlotForm;
import com.example.football.repository.BookingRepository;
import com.example.football.repository.FieldMaintenanceLogRepository;
import com.example.football.repository.TimeSlotRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class TimeSlotService {

    private final TimeSlotRepository timeSlotRepository;
    private final BookingRepository bookingRepository;
    private final FieldMaintenanceLogRepository maintenanceLogRepository;
    private final OperatingHoursService operatingHoursService;

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Transactional(readOnly = true)
    public List<TimeSlot> getActiveTimeSlots() {
        return timeSlotRepository.findByActiveTrueOrderByStartTimeAsc();
    }

    @Transactional(readOnly = true)
    public List<TimeSlot> getAllTimeSlots() {
        return timeSlotRepository.findAllByOrderByStartTimeAsc();
    }

    @Transactional(readOnly = true)
    public TimeSlot getTimeSlotById(Long id) {
        return timeSlotRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy khung giờ với ID: " + id));
    }

    @Transactional
    public TimeSlot saveOrUpdateTimeSlot(TimeSlotForm form) {
        if (form.getStartTime() == null || form.getEndTime() == null) {
            throw new IllegalArgumentException("Vui lòng chọn giờ bắt đầu và giờ kết thúc.");
        }
        if (!form.getEndTime().isAfter(form.getStartTime())) {
            throw new IllegalArgumentException("Giờ kết thúc ca đá phải sau giờ bắt đầu!");
        }
        if ((form.getStartTime().getMinute() != 0 && form.getStartTime().getMinute() != 30)
                || (form.getEndTime().getMinute() != 0 && form.getEndTime().getMinute() != 30)
                || form.getStartTime().getSecond() != 0 || form.getStartTime().getNano() != 0
                || form.getEndTime().getSecond() != 0 || form.getEndTime().getNano() != 0) {
            throw new IllegalArgumentException("Giờ bắt đầu và kết thúc phải đúng mốc 00 hoặc 30 phút.");
        }
        if (Duration.between(form.getStartTime(), form.getEndTime()).toMinutes() % 30 != 0) {
            throw new IllegalArgumentException("Thời lượng mỗi ca phải chia hết cho 30 phút.");
        }
        var hours = operatingHoursService.getOperatingHours();
        if (form.getStartTime().isBefore(hours.getOpeningTime())
                || form.getEndTime().isAfter(hours.getClosingTime())) {
            throw new IllegalArgumentException("Ca đá phải nằm trong giờ mở cửa và đóng cửa của cụm sân.");
        }
        if (!timeSlotRepository.findOverlappingSlots(form.getStartTime(), form.getEndTime(), form.getId()).isEmpty()) {
            throw new IllegalArgumentException("Khung giờ mới bị trùng với một ca đá đã khai báo.");
        }

        TimeSlot slot;
        boolean isNew = form.getId() == null;
        if (form.getId() != null) {
            slot = getTimeSlotById(form.getId());
        } else {
            slot = new TimeSlot();
        }

        slot.setStartTime(form.getStartTime());
        slot.setEndTime(form.getEndTime());
        slot.setSlotName("Ca " + form.getStartTime() + " - " + form.getEndTime());
        slot.setPeakHourExtraFee(form.getPeakHourExtraFee() != null ? form.getPeakHourExtraFee() : BigDecimal.ZERO);
        if (isNew) {
            slot.setActive(true);
        }

        TimeSlot saved = timeSlotRepository.save(slot);
        log.info("[OWNER TIMESLOT] Đã lưu khung giờ id={}, name='{}' ({}-{}), phụ phí={}",
                saved.getId(), saved.getSlotName(), saved.getStartTime(), saved.getEndTime(), saved.getPeakHourExtraFee());
        return saved;
    }

    @Transactional
    public List<Booking> toggleActiveStatus(Long id) {
        TimeSlot slot = getTimeSlotById(id);
        List<Booking> affectedBookings = slot.isActive() ? getUpcomingBookingsForTimeSlot(id) : List.of();
        slot.setActive(!slot.isActive());
        timeSlotRepository.save(slot);
        return affectedBookings;
    }

    @Transactional(readOnly = true)
    public List<Booking> getUpcomingBookingsForTimeSlot(Long id) {
        LocalDateTime now = LocalDateTime.now(VN_ZONE);
        return bookingRepository.findUpcomingBookingsForTimeSlot(id, now.toLocalDate(), now).stream()
                .filter(booking -> !LocalDateTime.of(booking.getBookingDate(),
                        booking.getEffectiveSlotStartTime()).isBefore(now))
                .toList();
    }

    @Transactional
    public void deleteTimeSlot(Long id) {
        TimeSlot slot = getTimeSlotById(id);
        if (bookingRepository.existsByTimeSlot_Id(id)) {
            throw new IllegalStateException("Không thể xóa ca đá vì đang có đơn đặt sân liên kết.");
        }
        if (maintenanceLogRepository.existsByTimeSlot_Id(id)) {
            throw new IllegalStateException("Không thể xóa ca đá vì đang được lịch tạm khóa tham chiếu.");
        }
        timeSlotRepository.delete(slot);
    }
}

