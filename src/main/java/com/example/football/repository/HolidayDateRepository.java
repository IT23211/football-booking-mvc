package com.example.football.repository;

import com.example.football.entity.HolidayDate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface HolidayDateRepository extends JpaRepository<HolidayDate, Long> {

    boolean existsByHolidayDate(LocalDate holidayDate);

    List<HolidayDate> findAllByOrderByHolidayDateAsc();
}
