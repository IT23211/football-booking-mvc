package com.example.football.repository;

import com.example.football.entity.FieldIncidentBooking;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface FieldIncidentBookingRepository extends JpaRepository<FieldIncidentBooking, Long> {

    @Query("""
            SELECT ib FROM FieldIncidentBooking ib
            JOIN FETCH ib.booking b
            JOIN FETCH b.field f
            JOIN FETCH b.timeSlot ts
            LEFT JOIN FETCH b.user u
            LEFT JOIN FETCH ib.contactedBy contactOwner
            WHERE ib.incident.id = :incidentId
            ORDER BY b.bookingDate, b.slotStartTime
            """)
    List<FieldIncidentBooking> findByIncidentIdWithBookings(@Param("incidentId") Long incidentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT ib FROM FieldIncidentBooking ib
            JOIN FETCH ib.incident i
            JOIN FETCH ib.booking b
            WHERE i.id = :incidentId AND b.id = :bookingId
            """)
    Optional<FieldIncidentBooking> findByIncidentAndBookingWithLock(@Param("incidentId") Long incidentId,
                                                                      @Param("bookingId") Long bookingId);
}
