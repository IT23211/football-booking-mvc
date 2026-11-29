package com.example.football.service;

import com.example.football.entity.HolidayDate;
import com.example.football.form.HolidayDateForm;
import com.example.football.repository.HolidayDateRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class HolidayDateService {

    private final HolidayDateRepository holidayDateRepository;

    @Transactional(readOnly = true)
    public List<HolidayDate> getAllHolidays() {
        return holidayDateRepository.findAllByOrderByHolidayDateAsc();
    }

    @Transactional
    public HolidayDate addHoliday(HolidayDateForm form) {
        if (holidayDateRepository.existsByHolidayDate(form.getHolidayDate())) {
            throw new IllegalArgumentException("Ngày lễ này đã được khai báo.");
        }
        return holidayDateRepository.save(HolidayDate.builder()
                .holidayDate(form.getHolidayDate())
                .name(form.getName().trim())
                .build());
    }

    @Transactional
    public void deleteHoliday(Long id) {
        if (!holidayDateRepository.existsById(id)) {
            throw new IllegalArgumentException("Không tìm thấy ngày lễ cần xóa.");
        }
        holidayDateRepository.deleteById(id);
    }
}
