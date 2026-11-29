package com.example.football.repository;

import com.example.football.entity.FieldIncident;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface FieldIncidentRepository extends JpaRepository<FieldIncident, Long> {

    @Query("""
            SELECT i FROM FieldIncident i
            JOIN FETCH i.field f
            LEFT JOIN FETCH i.timeSlot ts
            JOIN FETCH i.createdBy u
            ORDER BY i.incidentDate DESC, i.createdAt DESC
            """)
    List<FieldIncident> findAllWithDetails();

    @Query("""
            SELECT i FROM FieldIncident i
            JOIN FETCH i.field f
            LEFT JOIN FETCH i.timeSlot ts
            JOIN FETCH i.createdBy u
            WHERE i.id = :id
            """)
    Optional<FieldIncident> findByIdWithDetails(@Param("id") Long id);
}
