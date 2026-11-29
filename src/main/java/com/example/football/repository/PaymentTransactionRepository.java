package com.example.football.repository;

import com.example.football.entity.PaymentTransaction;
import com.example.football.enums.PaymentTransactionType;
import com.example.football.enums.TransactionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, Long> {

    @Query("""
            SELECT pt FROM PaymentTransaction pt
            JOIN FETCH pt.booking b
            JOIN FETCH b.field f
            JOIN FETCH b.timeSlot ts
            LEFT JOIN FETCH b.user u
            WHERE pt.txnRef = :txnRef
            """)
    Optional<PaymentTransaction> findByTxnRefWithBooking(@Param("txnRef") String txnRef);

    @Query("""
            SELECT pt FROM PaymentTransaction pt
            JOIN FETCH pt.booking b
            WHERE b.id = :bookingId
            ORDER BY pt.createdAt DESC
            """)
    List<PaymentTransaction> findByBookingId(@Param("bookingId") Long bookingId);

    boolean existsByBooking_IdAndTransactionTypeAndStatus(Long bookingId,
                                                           PaymentTransactionType transactionType,
                                                           TransactionStatus status);

    @Modifying
    @Query("""
            UPDATE PaymentTransaction pt
            SET pt.status = :status,
                pt.responseCode = :responseCode
            WHERE pt.booking.id = :bookingId
              AND pt.transactionType = com.example.football.enums.PaymentTransactionType.PAYMENT
              AND pt.status = com.example.football.enums.TransactionStatus.PENDING
              AND pt.id <> :successfulTransactionId
            """)
    int closeOtherPendingPayments(@Param("bookingId") Long bookingId,
                                          @Param("successfulTransactionId") Long successfulTransactionId,
                                          @Param("status") TransactionStatus status,
                                          @Param("responseCode") String responseCode);

    @Query("""
            SELECT pt FROM PaymentTransaction pt
            JOIN FETCH pt.booking b
            JOIN FETCH b.field f
            LEFT JOIN FETCH b.user u
            LEFT JOIN FETCH pt.recordedBy recorder
            ORDER BY pt.createdAt DESC
            """)
    List<PaymentTransaction> findAllWithBookingDetails();

    @Query("""
            SELECT pt FROM PaymentTransaction pt
            JOIN FETCH pt.booking b
            JOIN FETCH b.field f
            JOIN FETCH b.timeSlot ts
            LEFT JOIN FETCH b.user u
            LEFT JOIN FETCH pt.recordedBy recorder
            WHERE f.createdBy.username = :ownerUsername
            ORDER BY pt.createdAt DESC
            """)
    List<PaymentTransaction> findAllWithBookingDetailsForOwner(@Param("ownerUsername") String ownerUsername);

    @Query("""
            SELECT pt FROM PaymentTransaction pt
            JOIN FETCH pt.booking b
            JOIN FETCH b.field f
            LEFT JOIN FETCH b.user u
            WHERE u.username = :username
            ORDER BY pt.createdAt DESC
            """)
    List<PaymentTransaction> findAllForCustomer(@Param("username") String username);

    @Query("""
            SELECT pt FROM PaymentTransaction pt
            JOIN FETCH pt.booking b
            JOIN FETCH b.field f
            LEFT JOIN FETCH b.user u
            WHERE pt.transactionType = com.example.football.enums.PaymentTransactionType.REFUND
              AND pt.status = com.example.football.enums.TransactionStatus.PENDING
            ORDER BY pt.createdAt ASC
            """)
    List<PaymentTransaction> findPendingRefunds();

    @Query("""
            SELECT pt FROM PaymentTransaction pt
            JOIN FETCH pt.booking b
            JOIN FETCH b.field f
            LEFT JOIN FETCH b.user u
            WHERE f.createdBy.username = :ownerUsername
              AND pt.transactionType = com.example.football.enums.PaymentTransactionType.REFUND
              AND pt.status = com.example.football.enums.TransactionStatus.PENDING
            ORDER BY pt.createdAt ASC
            """)
    List<PaymentTransaction> findPendingRefundsForOwner(@Param("ownerUsername") String ownerUsername);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT pt FROM PaymentTransaction pt
            JOIN FETCH pt.booking b
            WHERE pt.id = :id
            """)
    Optional<PaymentTransaction> findByIdWithBookingAndLock(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT pt FROM PaymentTransaction pt
            JOIN FETCH pt.booking b
            JOIN FETCH b.field f
            WHERE pt.id = :id AND f.createdBy.username = :ownerUsername
            """)
    Optional<PaymentTransaction> findByIdWithBookingAndOwnerAndLock(@Param("id") Long id,
                                                                    @Param("ownerUsername") String ownerUsername);

    @Query("""
            SELECT pt FROM PaymentTransaction pt
            JOIN FETCH pt.booking b
            JOIN FETCH b.field f
            WHERE pt.transactionType = com.example.football.enums.PaymentTransactionType.PAYMENT
              AND pt.status = com.example.football.enums.TransactionStatus.SUCCESS
              AND pt.paidAt >= :from
              AND pt.paidAt < :to
              AND b.paymentStatus = com.example.football.enums.PaymentStatus.PAID
              AND b.status = com.example.football.enums.BookingStatus.COMPLETED
            """)
    List<PaymentTransaction> findCompletedBookingPayments(@Param("from") LocalDateTime from,
                                                           @Param("to") LocalDateTime to);

    @Query("""
            SELECT pt FROM PaymentTransaction pt
            JOIN FETCH pt.booking b
            JOIN FETCH b.field f
            WHERE pt.transactionType = com.example.football.enums.PaymentTransactionType.REFUND
              AND pt.status = com.example.football.enums.TransactionStatus.SUCCESS
              AND pt.paidAt >= :from
              AND pt.paidAt < :to
            """)
    List<PaymentTransaction> findCompletedRefunds(@Param("from") LocalDateTime from,
                                                   @Param("to") LocalDateTime to);

    @Query("""
            SELECT pt FROM PaymentTransaction pt
            JOIN FETCH pt.booking b
            JOIN FETCH b.field f
            LEFT JOIN FETCH pt.recordedBy recorder
            LEFT JOIN FETCH pt.originalTransaction original
            WHERE f.createdBy.username = :ownerUsername
              AND (:fieldId IS NULL OR f.id = :fieldId)
              AND pt.transactionType IN (
                  com.example.football.enums.PaymentTransactionType.PAYMENT,
                  com.example.football.enums.PaymentTransactionType.REFUND
              )
              AND pt.status = com.example.football.enums.TransactionStatus.SUCCESS
              AND pt.paidAt >= :from
              AND pt.paidAt < :to
              AND pt.paidAt <= :asOf
            ORDER BY pt.paidAt ASC, pt.id ASC
            """)
    List<PaymentTransaction> findVerifiedTransactionsForReport(@Param("ownerUsername") String ownerUsername,
                                                               @Param("fieldId") Long fieldId,
                                                               @Param("from") LocalDateTime from,
                                                               @Param("to") LocalDateTime to,
                                                               @Param("asOf") LocalDateTime asOf);

    @Query("""
            SELECT pt FROM PaymentTransaction pt
            JOIN FETCH pt.booking b
            JOIN FETCH b.field f
            LEFT JOIN FETCH pt.originalTransaction original
            WHERE f.createdBy.username = :ownerUsername
              AND (:fieldId IS NULL OR f.id = :fieldId)
              AND pt.transactionType = com.example.football.enums.PaymentTransactionType.REFUND
              AND pt.status = com.example.football.enums.TransactionStatus.SUCCESS
              AND pt.paidAt <= :asOf
            """)
    List<PaymentTransaction> findSuccessfulRefundsAsOf(@Param("ownerUsername") String ownerUsername,
                                                        @Param("fieldId") Long fieldId,
                                                        @Param("asOf") LocalDateTime asOf);

    @Query("""
            SELECT COALESCE(SUM(pt.amount), 0) FROM PaymentTransaction pt
            JOIN pt.booking b
            JOIN b.field f
            WHERE f.createdBy.username = :ownerUsername
              AND (:fieldId IS NULL OR f.id = :fieldId)
              AND pt.transactionType = com.example.football.enums.PaymentTransactionType.REFUND
              AND pt.status = com.example.football.enums.TransactionStatus.PENDING
              AND pt.createdAt <= :asOf
            """)
    java.math.BigDecimal sumPendingRefundsForOwner(@Param("ownerUsername") String ownerUsername,
                                                   @Param("fieldId") Long fieldId,
                                                   @Param("asOf") LocalDateTime asOf);
}
