package com.example.football.repository;

import com.example.football.entity.FinancialAllocationHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface FinancialAllocationHistoryRepository extends JpaRepository<FinancialAllocationHistory, Long> {
    @Query("""
            SELECT a FROM FinancialAllocationHistory a
            LEFT JOIN FETCH a.booking b
            LEFT JOIN FETCH b.field f
            WHERE a.financialRecord.id IN :recordIds
              AND a.validFrom <= :asOf
              AND (a.validTo IS NULL OR a.validTo > :asOf)
            """)
    List<FinancialAllocationHistory> findValidForRecordsAsOf(@Param("recordIds") List<Long> recordIds,
                                                             @Param("asOf") LocalDateTime asOf);

    @Modifying
    @Query("""
            UPDATE FinancialAllocationHistory a
            SET a.validTo = :validTo
            WHERE a.financialRecord.id = :recordId
              AND a.validTo IS NULL
            """)
    int closeCurrentAllocations(@Param("recordId") Long recordId,
                                @Param("validTo") LocalDateTime validTo);
}
