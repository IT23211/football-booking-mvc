package com.example.football.service;

import com.example.football.entity.OperatingHours;
import com.example.football.form.OperatingHoursForm;
import com.example.football.repository.OperatingHoursRepository;
import com.example.football.repository.TimeSlotRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalTime;

@Service
@RequiredArgsConstructor
public class OperatingHoursService {

    private final OperatingHoursRepository operatingHoursRepository;
    private final TimeSlotRepository timeSlotRepository;

    @Transactional
    public OperatingHours getOperatingHours() {
        return operatingHoursRepository.findById(OperatingHours.SINGLETON_ID)
                .orElseGet(() -> operatingHoursRepository.save(OperatingHours.builder()
                        .id(OperatingHours.SINGLETON_ID)
                        .openingTime(LocalTime.of(7, 0))
                        .closingTime(LocalTime.of(22, 0))
                        .build()));
    }

    @Transactional
    public OperatingHours updateOperatingHours(OperatingHoursForm form) {
        validateTime(form.getOpeningTime(), "Giờ mở cửa");
        validateTime(form.getClosingTime(), "Giờ đóng cửa");
        if (!form.getOpeningTime().isBefore(form.getClosingTime())) {
            throw new IllegalArgumentException("Giờ đóng cửa phải sau giờ mở cửa.");
        }
        boolean hasOutsideSlots = timeSlotRepository.findAllByOrderByStartTimeAsc().stream()
                .anyMatch(slot -> slot.getStartTime().isBefore(form.getOpeningTime())
                        || slot.getEndTime().isAfter(form.getClosingTime()));
        if (hasOutsideSlots) {
            throw new IllegalStateException("Không thể đổi giờ mở cửa vì đang có ca đá nằm ngoài khung giờ mới.");
        }

        OperatingHours hours = getOperatingHours();
        hours.setOpeningTime(form.getOpeningTime());
        hours.setClosingTime(form.getClosingTime());
        return operatingHoursRepository.save(hours);
    }

    private void validateTime(LocalTime time, String label) {
        if (time == null || time.getMinute() != 0 && time.getMinute() != 30
                || time.getSecond() != 0 || time.getNano() != 0) {
            throw new IllegalArgumentException(label + " phải nằm đúng mốc 00 hoặc 30 phút.");
        }
    }
}
