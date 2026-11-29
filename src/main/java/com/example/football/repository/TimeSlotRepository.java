package com.example.football.repository;

import com.example.football.entity.TimeSlot;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalTime;
import java.util.List;

@Repository
public interface TimeSlotRepository extends JpaRepository<TimeSlot, Long> {

    List<TimeSlot> findByActiveTrueOrderByStartTimeAsc();

    List<TimeSlot> findAllByOrderByStartTimeAsc();

    @Query("""
            SELECT s FROM TimeSlot s
            WHERE s.startTime < :endTime
              AND s.endTime > :startTime
              AND (:excludeId IS NULL OR s.id <> :excludeId)
            ORDER BY s.startTime ASC
            """)
    List<TimeSlot> findOverlappingSlots(@Param("startTime") LocalTime startTime,
                                        @Param("endTime") LocalTime endTime,
                                        @Param("excludeId") Long excludeId);
}
