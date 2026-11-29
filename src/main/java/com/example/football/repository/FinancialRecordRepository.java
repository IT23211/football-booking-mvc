package com.example.football.repository;

import com.example.football.entity.FinancialRecord;
import com.example.football.enums.FinancialRecordStatus;
import com.example.football.enums.FinancialRecordType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface FinancialRecordRepository extends JpaRepository<FinancialRecord, Long> {
    @Query("""
            SELECT r FROM FinancialRecord r
            LEFT JOIN FETCH r.booking b
            LEFT JOIN FETCH b.field bf
            LEFT JOIN FETCH r.field f
            LEFT JOIN FETCH r.recordedBy recorder
            LEFT JOIN FETCH r.originalPaymentTransaction originalPayment
            LEFT JOIN FETCH r.originalFinancialRecord originalRecord
            WHERE r.owner.username = :ownerUsername
              AND r.status = com.example.football.enums.FinancialRecordStatus.VERIFIED
              AND r.verifiedAt >= :from
              AND r.verifiedAt < :to
              AND r.verifiedAt <= :asOf
              AND (:fieldId IS NULL
                   OR EXISTS (
                       SELECT a.id FROM FinancialAllocationHistory a
                       WHERE a.financialRecord = r
                         AND a.validFrom <= :asOf
                         AND (a.validTo IS NULL OR a.validTo > :asOf)
                         AND a.booking.field.id = :fieldId
                   )
                   OR (
                       NOT EXISTS (
                       SELECT activeAllocation.id FROM FinancialAllocationHistory activeAllocation
                       WHERE activeAllocation.financialRecord = r
                         AND activeAllocation.validFrom <= :asOf
                         AND (activeAllocation.validTo IS NULL OR activeAllocation.validTo > :asOf)
                       )
                       AND (r.field.id = :fieldId OR bf.id = :fieldId)
                   ))
            """)
    List<FinancialRecord> findVerifiedRecordsForReport(@Param("ownerUsername") String ownerUsername,
                                                        @Param("fieldId") Long fieldId,
                                                        @Param("from") LocalDateTime from,
                                                        @Param("to") LocalDateTime to,
                                                        @Param("asOf") LocalDateTime asOf);

    @Query("""
            SELECT r FROM FinancialRecord r
            WHERE r.owner.username = :ownerUsername
              AND r.status = com.example.football.enums.FinancialRecordStatus.VERIFIED
              AND r.recordType = com.example.football.enums.FinancialRecordType.DECREASE_ADJUSTMENT
              AND r.verifiedAt <= :asOf
            """)
    List<FinancialRecord> findVerifiedDecreasesAsOf(@Param("ownerUsername") String ownerUsername,
                                                     @Param("asOf") LocalDateTime asOf);

    @Query("""
            SELECT COALESCE(SUM(r.amount), 0) FROM FinancialRecord r
            WHERE r.owner.username = :ownerUsername
              AND r.recordType = com.example.football.enums.FinancialRecordType.EXTERNAL_REFUND
              AND r.status = com.example.football.enums.FinancialRecordStatus.PENDING
              AND r.createdAt <= :asOf
              AND (:fieldId IS NULL OR r.field.id = :fieldId OR r.booking.field.id = :fieldId)
            """)
    java.math.BigDecimal sumPendingRefunds(@Param("ownerUsername") String ownerUsername,
                                           @Param("fieldId") Long fieldId,
                                           @Param("asOf") LocalDateTime asOf);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT r FROM FinancialRecord r
            LEFT JOIN FETCH r.booking b
            WHERE r.id = :id AND r.owner.username = :ownerUsername
            """)
    Optional<FinancialRecord> findByIdForOwnerWithLock(@Param("id") Long id,
                                                        @Param("ownerUsername") String ownerUsername);
}
