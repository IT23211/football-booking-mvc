package com.example.football.service;

import com.example.football.entity.*;
import com.example.football.enums.IncidentContactStatus;
import com.example.football.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class FieldIncidentService {

    private final FootballFieldRepository fieldRepository;
    private final TimeSlotRepository timeSlotRepository;
    private final FieldMaintenanceLogRepository maintenanceLogRepository;
    private final FieldIncidentRepository incidentRepository;
    private final FieldIncidentBookingRepository incidentBookingRepository;
    private final BookingRepository bookingRepository;
    private final UserRepository userRepository;
    private final BookingService bookingService;

    @Transactional
    public FieldIncident createIncident(Long fieldId,
                                        LocalDate incidentDate,
                                        Long timeSlotId,
                                        String reason,
                                        String ownerUsername) {
        LocalDate today = LocalDate.now(PromotionService.VN_ZONE);
        if (incidentDate == null || incidentDate.isBefore(today)) {
            throw new IllegalArgumentException("Ngày ghi nhận sự cố không được ở trong quá khứ.");
        }
        String normalizedReason = reason == null ? "" : reason.trim();
        if (normalizedReason.isBlank() || normalizedReason.length() > 255) {
            throw new IllegalArgumentException("Vui lòng nhập nội dung sự cố (tối đa 255 ký tự).");
        }

        FootballField field = fieldRepository.findByIdWithLock(fieldId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy sân bóng."));
        TimeSlot slot = timeSlotId == null ? null : timeSlotRepository.findById(timeSlotId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy ca đá."));
        User owner = userRepository.findByUsername(ownerUsername)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy tài khoản Chủ sân."));

        List<FieldMaintenanceLog> existingLogs =
                maintenanceLogRepository.findByFieldIdAndDate(fieldId, incidentDate);
        boolean overlapsExistingLock = existingLogs.stream().anyMatch(log ->
                log.getTimeSlot() == null || slot == null
                        || Objects.equals(log.getTimeSlot().getId(), slot.getId()));
        if (overlapsExistingLock) {
            throw new IllegalStateException("Sân/khung giờ đã có lịch khóa trong ngày này.");
        }

        LocalDateTime now = LocalDateTime.now(PromotionService.VN_ZONE);
        List<Booking> affectedBookings = bookingRepository
                .findAffectedBookingsForIncident(fieldId, incidentDate, now).stream()
                .filter(booking -> slot == null || overlaps(slot.getStartTime(), slot.getEndTime(),
                        booking.getEffectiveSlotStartTime(), booking.getEffectiveSlotEndTime()))
                .toList();

        FieldIncident incident = incidentRepository.save(FieldIncident.builder()
                .field(field)
                .incidentDate(incidentDate)
                .timeSlot(slot)
                .reason(normalizedReason)
                .createdBy(owner)
                .build());

        maintenanceLogRepository.save(FieldMaintenanceLog.builder()
                .field(field)
                .maintenanceDate(incidentDate)
                .timeSlot(slot)
                .reason(normalizedReason)
                .createdBy(owner)
                .incident(incident)
                .build());

        for (Booking booking : affectedBookings) {
            incidentBookingRepository.save(FieldIncidentBooking.builder()
                    .incident(incident)
                    .booking(booking)
                    .contactStatus(IncidentContactStatus.PENDING)
                    .build());
        }
        return incident;
    }

    @Transactional(readOnly = true)
    public List<FieldIncident> getAllIncidents() {
        return incidentRepository.findAllWithDetails();
    }

    @Transactional(readOnly = true)
    public FieldIncident getIncident(Long incidentId) {
        return incidentRepository.findByIdWithDetails(incidentId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy hồ sơ sự cố."));
    }

    @Transactional(readOnly = true)
    public List<FieldIncidentBooking> getAffectedBookings(Long incidentId) {
        getIncident(incidentId);
        return incidentBookingRepository.findByIncidentIdWithBookings(incidentId);
    }

    @Transactional
    public void updateCustomerContact(Long incidentId,
                                      Long bookingId,
                                      IncidentContactStatus contactStatus,
                                      String contactNote,
                                      String ownerUsername) {
        FieldIncidentBooking affected = incidentBookingRepository
                .findByIncidentAndBookingWithLock(incidentId, bookingId)
                .orElseThrow(() -> new IllegalArgumentException("Đơn không thuộc hồ sơ sự cố này."));
        String normalizedNote = contactNote == null ? "" : contactNote.trim();
        if (normalizedNote.length() > 500) {
            throw new IllegalArgumentException("Nội dung liên hệ tối đa 500 ký tự.");
        }
        User owner = userRepository.findByUsername(ownerUsername)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy tài khoản Chủ sân."));
        affected.setContactStatus(contactStatus);
        affected.setContactNote(normalizedNote.isBlank() ? null : normalizedNote);
        affected.setContactedBy(owner);
        incidentBookingRepository.save(affected);
    }

    @Transactional
    public void cancelAffectedBooking(Long incidentId, Long bookingId, String ownerUsername) {
        FieldIncidentBooking affected = incidentBookingRepository
                .findByIncidentAndBookingWithLock(incidentId, bookingId)
                .orElseThrow(() -> new IllegalArgumentException("Đơn không thuộc hồ sơ sự cố này."));
        FieldIncident incident = affected.getIncident();
        if (!Objects.equals(incident.getField().getId(), affected.getBooking().getField().getId())
                || !incident.getIncidentDate().equals(affected.getBooking().getBookingDate())
                || (incident.getTimeSlot() != null && !overlaps(
                incident.getTimeSlot().getStartTime(), incident.getTimeSlot().getEndTime(),
                affected.getBooking().getEffectiveSlotStartTime(), affected.getBooking().getEffectiveSlotEndTime()))) {
            throw new IllegalStateException("Đơn đặt sân không còn khớp với phạm vi sự cố.");
        }
        bookingService.cancelBookingDueToIncident(bookingId, ownerUsername, incident.getReason());
        if (affected.getContactStatus() == IncidentContactStatus.PENDING) {
            affected.setContactStatus(IncidentContactStatus.CONTACTED);
        }
        incidentBookingRepository.save(affected);
    }

    private boolean overlaps(java.time.LocalTime firstStart,
                             java.time.LocalTime firstEnd,
                             java.time.LocalTime secondStart,
                             java.time.LocalTime secondEnd) {
        return firstStart.isBefore(secondEnd) && firstEnd.isAfter(secondStart);
    }
}
