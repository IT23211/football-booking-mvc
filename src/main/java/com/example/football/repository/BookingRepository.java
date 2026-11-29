package com.example.football.repository;

import com.example.football.entity.Booking;
import com.example.football.enums.BookingSource;
import com.example.football.enums.BookingStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface BookingRepository extends JpaRepository<Booking, Long> {

    /**
     * Lấy danh sách ID các khung giờ đang bị khóa (PENDING_PAYMENT, CONFIRMED, COMPLETED)
     * của một sân bóng trong ngày được chọn.
     * Khi đơn chuyển sang EXPIRED_UNPAID, CANCELLED_NO_REFUND hoặc NO_SHOW, khung giờ tự động mở khóa!
     */
    @Query("""
            SELECT b.timeSlot.id FROM Booking b
            WHERE b.field.id = :fieldId
              AND b.bookingDate = :bookingDate
              AND (b.status = com.example.football.enums.BookingStatus.CONFIRMED
                   OR b.status = com.example.football.enums.BookingStatus.ARRIVED
                   OR b.status = com.example.football.enums.BookingStatus.NO_SHOW_PENDING
                   OR b.status = com.example.football.enums.BookingStatus.NO_SHOW
                   OR b.status = com.example.football.enums.BookingStatus.COMPLETED
                   OR (b.status = com.example.football.enums.BookingStatus.PENDING_PAYMENT
                       AND b.holdExpiresAt > :now))
            """)
    List<Long> findLockedTimeSlotIds(@Param("fieldId") Long fieldId,
                                     @Param("bookingDate") LocalDate bookingDate,
                                     @Param("now") LocalDateTime now);

    /**
     * Khóa bi quan (PESSIMISTIC_WRITE) kiểm tra xem khung giờ đã có người giữ chỗ hoặc chốt đơn chưa.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT b FROM Booking b
            WHERE b.field.id = :fieldId
              AND b.timeSlot.id = :timeSlotId
              AND b.bookingDate = :bookingDate
              AND b.status IN (
                  com.example.football.enums.BookingStatus.PENDING_PAYMENT,
                  com.example.football.enums.BookingStatus.CONFIRMED,
                  com.example.football.enums.BookingStatus.ARRIVED,
                  com.example.football.enums.BookingStatus.NO_SHOW_PENDING,
                  com.example.football.enums.BookingStatus.NO_SHOW,
                  com.example.football.enums.BookingStatus.COMPLETED
              )
            """)
    List<Booking> findActiveBookingsWithLock(@Param("fieldId") Long fieldId,
                                             @Param("timeSlotId") Long timeSlotId,
                                             @Param("bookingDate") LocalDate bookingDate);

    @Query("""
            SELECT b FROM Booking b
            JOIN FETCH b.timeSlot ts
            WHERE b.field.id = :fieldId
              AND b.bookingDate = :bookingDate
              AND (b.status = com.example.football.enums.BookingStatus.CONFIRMED
                   OR b.status = com.example.football.enums.BookingStatus.ARRIVED
                   OR b.status = com.example.football.enums.BookingStatus.NO_SHOW_PENDING
                   OR b.status = com.example.football.enums.BookingStatus.NO_SHOW
                   OR b.status = com.example.football.enums.BookingStatus.COMPLETED
                   OR (b.status = com.example.football.enums.BookingStatus.PENDING_PAYMENT
                       AND b.holdExpiresAt > :now))
            """)
    List<Booking> findActiveBookingsForFieldAndDate(@Param("fieldId") Long fieldId,
                                                    @Param("bookingDate") LocalDate bookingDate,
                                                    @Param("now") LocalDateTime now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT b FROM Booking b
            JOIN FETCH b.timeSlot ts
            WHERE b.field.id = :fieldId
              AND b.bookingDate = :bookingDate
              AND (b.status = com.example.football.enums.BookingStatus.CONFIRMED
                   OR b.status = com.example.football.enums.BookingStatus.ARRIVED
                   OR b.status = com.example.football.enums.BookingStatus.NO_SHOW_PENDING
                   OR b.status = com.example.football.enums.BookingStatus.NO_SHOW
                   OR b.status = com.example.football.enums.BookingStatus.COMPLETED
                   OR (b.status = com.example.football.enums.BookingStatus.PENDING_PAYMENT
                       AND b.holdExpiresAt > :now))
            """)
    List<Booking> findActiveBookingsForFieldAndDateWithLock(@Param("fieldId") Long fieldId,
                                                            @Param("bookingDate") LocalDate bookingDate,
                                                            @Param("now") LocalDateTime now);

    @Query("""
            SELECT b FROM Booking b
            JOIN FETCH b.field f
            JOIN FETCH b.timeSlot ts
            WHERE b.bookingDate = :bookingDate
              AND (b.status = com.example.football.enums.BookingStatus.CONFIRMED
                   OR b.status = com.example.football.enums.BookingStatus.ARRIVED
                   OR b.status = com.example.football.enums.BookingStatus.NO_SHOW_PENDING
                   OR b.status = com.example.football.enums.BookingStatus.NO_SHOW
                   OR b.status = com.example.football.enums.BookingStatus.COMPLETED
                   OR (b.status = com.example.football.enums.BookingStatus.PENDING_PAYMENT
                       AND b.holdExpiresAt > :now))
            ORDER BY b.slotStartTime ASC
            """)
    List<Booking> findActiveBookingsByDateWithDetails(@Param("bookingDate") LocalDate bookingDate,
                                                      @Param("now") LocalDateTime now);

    /**
     * Kiểm tra xem khách hàng hiện tại có đang giữ chỗ đơn nào ở trạng thái PENDING_PAYMENT chưa hết hạn không.
     * (Quy tắc: Mỗi tài khoản chỉ được giữ tối đa 1 đơn PENDING_PAYMENT tại một thời điểm).
     */
    @Query("""
            SELECT COUNT(b) FROM Booking b
            WHERE b.user.id = :userId
              AND b.status = com.example.football.enums.BookingStatus.PENDING_PAYMENT
              AND b.holdExpiresAt > :now
            """)
    long countActivePendingBookingsByUser(@Param("userId") Long userId,
                                          @Param("now") LocalDateTime now);

    /**
     * Quét toàn bộ các đơn PENDING_PAYMENT đã quá hạn 10 phút để BookingCleanupScheduler
     * tự động chuyển sang EXPIRED_UNPAID, nhả khóa sân và cộng +1 Strike cho User.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT b FROM Booking b
            LEFT JOIN FETCH b.user u
            LEFT JOIN FETCH b.cancelledBy canceller
            JOIN FETCH b.field f
            JOIN FETCH b.timeSlot ts
            WHERE b.status = com.example.football.enums.BookingStatus.PENDING_PAYMENT
              AND b.holdExpiresAt <= :now
            """)
    List<Booking> findExpiredPendingBookingsWithLock(@Param("now") LocalDateTime now);

    @Query("""
            SELECT b FROM Booking b
            LEFT JOIN FETCH b.user u
            LEFT JOIN FETCH b.cancelledBy canceller
            JOIN FETCH b.field f
            JOIN FETCH b.timeSlot ts
            WHERE b.id = :id
            """)
    Optional<Booking> findByIdWithDetails(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT b FROM Booking b
            LEFT JOIN FETCH b.user u
            JOIN FETCH b.field f
            JOIN FETCH b.timeSlot ts
            WHERE b.id = :id
            """)
    Optional<Booking> findByIdWithDetailsAndLock(@Param("id") Long id);

    @Query("""
            SELECT b FROM Booking b
            LEFT JOIN FETCH b.user u
            JOIN FETCH b.field f
            JOIN FETCH b.timeSlot ts
            WHERE b.bookingCode = :bookingCode
            """)
    Optional<Booking> findByBookingCode(@Param("bookingCode") String bookingCode);

    @Query("""
            SELECT b FROM Booking b
            JOIN FETCH b.user u
            JOIN FETCH b.field f
            JOIN FETCH b.timeSlot ts
            WHERE u.username = :username
            ORDER BY b.bookingDate DESC, b.slotStartTime DESC, b.createdAt DESC
            """)
    List<Booking> findByUsernameWithDetails(@Param("username") String username);

    @Query("""
            SELECT b FROM Booking b
            LEFT JOIN FETCH b.user u
            JOIN FETCH b.field f
            JOIN FETCH b.timeSlot ts
            WHERE (:bookingDate IS NULL OR b.bookingDate = :bookingDate)
              AND (:status IS NULL OR b.status = :status)
            ORDER BY b.bookingDate DESC, b.slotStartTime ASC, b.createdAt DESC
            """)
    List<Booking> findAllForOwner(@Param("bookingDate") LocalDate bookingDate,
                                  @Param("status") BookingStatus status);

    @Query("""
            SELECT b FROM Booking b
            LEFT JOIN FETCH b.user u
            JOIN FETCH b.field f
            JOIN FETCH b.timeSlot ts
            WHERE (:bookingDate IS NULL OR b.bookingDate = :bookingDate)
              AND (:status IS NULL OR b.status = :status)
              AND (:fieldId IS NULL OR f.id = :fieldId)
              AND (:source IS NULL OR b.bookingSource = :source)
              AND (:search IS NULL OR
                   LOWER(b.bookingCode) LIKE LOWER(CONCAT('%', :search, '%')) OR
                   LOWER(b.customerName) LIKE LOWER(CONCAT('%', :search, '%')) OR
                   b.customerPhone LIKE CONCAT('%', :search, '%'))
            ORDER BY b.bookingDate DESC, b.slotStartTime ASC, b.createdAt DESC
            """)
    List<Booking> findForOwner(@Param("bookingDate") LocalDate bookingDate,
                               @Param("status") BookingStatus status,
                               @Param("fieldId") Long fieldId,
                               @Param("source") BookingSource source,
                               @Param("search") String search);

    @Query("""
            SELECT b FROM Booking b
            LEFT JOIN FETCH b.user u
            JOIN FETCH b.field f
            JOIN FETCH b.timeSlot ts
            WHERE f.createdBy.username = :ownerUsername
              AND (:bookingDate IS NULL OR b.bookingDate = :bookingDate)
              AND (:status IS NULL OR b.status = :status)
            ORDER BY b.bookingDate DESC, b.slotStartTime ASC, b.createdAt DESC
            """)
    List<Booking> findForOwnerDashboard(@Param("ownerUsername") String ownerUsername,
                                        @Param("bookingDate") LocalDate bookingDate,
                                        @Param("status") BookingStatus status);

    @Query("""
            SELECT b FROM Booking b
            JOIN FETCH b.field f
            JOIN FETCH b.timeSlot ts
            LEFT JOIN FETCH b.user u
            WHERE b.field.id = :fieldId
              AND b.bookingDate = :date
              AND (b.status = com.example.football.enums.BookingStatus.CONFIRMED
                   OR b.status = com.example.football.enums.BookingStatus.ARRIVED
                   OR b.status = com.example.football.enums.BookingStatus.NO_SHOW_PENDING
                   OR (b.status = com.example.football.enums.BookingStatus.PENDING_PAYMENT
                       AND b.holdExpiresAt > :now))
            ORDER BY b.slotStartTime ASC
            """)
    List<Booking> findAffectedBookingsForIncident(@Param("fieldId") Long fieldId,
                                                   @Param("date") LocalDate date,
                                                   @Param("now") LocalDateTime now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT b FROM Booking b
            JOIN FETCH b.field f
            JOIN FETCH b.timeSlot ts
            WHERE b.status = com.example.football.enums.BookingStatus.CONFIRMED
              AND (b.bookingDate < :date
                   OR (b.bookingDate = :date AND b.slotStartTime <= :time))
            """)
    List<Booking> findConfirmedBookingsDueForCheckIn(@Param("date") LocalDate date,
                                                     @Param("time") LocalTime time);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT b FROM Booking b
            JOIN FETCH b.field f
            JOIN FETCH b.timeSlot ts
            WHERE b.status = com.example.football.enums.BookingStatus.NO_SHOW_PENDING
              AND (b.bookingDate < :date
                   OR (b.bookingDate = :date AND b.slotStartTime <= :graceCutoff))
            """)
    List<Booking> findNoShowBookingsPastGrace(@Param("date") LocalDate date,
                                               @Param("graceCutoff") LocalTime graceCutoff);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT b FROM Booking b
            JOIN FETCH b.field f
            JOIN FETCH b.timeSlot ts
            WHERE b.status = com.example.football.enums.BookingStatus.ARRIVED
              AND (b.bookingDate < :date
                   OR (b.bookingDate = :date AND b.slotEndTime <= :time))
            """)
    List<Booking> findArrivedBookingsPastEnd(@Param("date") LocalDate date,
                                              @Param("time") LocalTime time);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT b FROM Booking b
            JOIN FETCH b.field f
            JOIN FETCH b.timeSlot ts
            WHERE b.status = com.example.football.enums.BookingStatus.NO_SHOW
              AND (b.bookingDate < :date
                   OR (b.bookingDate = :date AND b.slotEndTime <= :time))
            """)
    List<Booking> findNoShowBookingsPastEnd(@Param("date") LocalDate date,
                                            @Param("time") LocalTime time);

    @Query("""
            SELECT b FROM Booking b
            JOIN FETCH b.field f
            JOIN FETCH b.timeSlot ts
            LEFT JOIN FETCH b.user u
            WHERE f.id = :fieldId
              AND b.bookingDate >= :today
              AND b.status IN (
                  com.example.football.enums.BookingStatus.PENDING_PAYMENT,
                  com.example.football.enums.BookingStatus.CONFIRMED,
                  com.example.football.enums.BookingStatus.ARRIVED,
                  com.example.football.enums.BookingStatus.NO_SHOW_PENDING,
                  com.example.football.enums.BookingStatus.NO_SHOW,
                  com.example.football.enums.BookingStatus.COMPLETED
              )
              AND (b.status <> com.example.football.enums.BookingStatus.PENDING_PAYMENT
                   OR b.holdExpiresAt > :now)
            ORDER BY b.bookingDate ASC, b.slotStartTime ASC
            """)
    List<Booking> findUpcomingBookingsForField(@Param("fieldId") Long fieldId,
                                               @Param("today") LocalDate today,
                                               @Param("now") LocalDateTime now);

    @Query("""
            SELECT COUNT(b) > 0 FROM Booking b
            WHERE b.field.id = :fieldId
              AND (b.bookingDate > :today OR (b.bookingDate = :today AND b.slotStartTime > :currentTime))
              AND (b.status = com.example.football.enums.BookingStatus.CONFIRMED
                   OR b.status = com.example.football.enums.BookingStatus.ARRIVED
                   OR b.status = com.example.football.enums.BookingStatus.NO_SHOW_PENDING
                   OR b.status = com.example.football.enums.BookingStatus.NO_SHOW
                   OR b.status = com.example.football.enums.BookingStatus.COMPLETED
                   OR (b.status = com.example.football.enums.BookingStatus.PENDING_PAYMENT
                       AND b.holdExpiresAt > :now))
            """)
    boolean existsValidFutureBookingForField(@Param("fieldId") Long fieldId,
                                             @Param("today") LocalDate today,
                                             @Param("currentTime") LocalTime currentTime,
                                             @Param("now") LocalDateTime now);

    /** Chỉ tính tiền của ca đã hoàn tất và chưa bị hoàn trả. */
    @Query("""
            SELECT COALESCE(SUM(b.paidAmount), 0) FROM Booking b
            WHERE b.bookingDate = :date
              AND b.paymentStatus = com.example.football.enums.PaymentStatus.PAID
              AND b.status = com.example.football.enums.BookingStatus.COMPLETED
            """)
    BigDecimal calculateDailyRevenue(@Param("date") LocalDate date);

    @Query("""
            SELECT COALESCE(SUM(b.paidAmount), 0) FROM Booking b
            JOIN b.field f
            WHERE f.createdBy.username = :ownerUsername
              AND b.bookingDate = :date
              AND b.paymentStatus = com.example.football.enums.PaymentStatus.PAID
              AND b.status = com.example.football.enums.BookingStatus.COMPLETED
            """)
    BigDecimal calculateDailyRevenueForOwner(@Param("date") LocalDate date,
                                             @Param("ownerUsername") String ownerUsername);

    /** Chỉ tính tiền của ca đã hoàn tất và chưa bị hoàn trả. */
    @Query("""
            SELECT COALESCE(SUM(b.paidAmount), 0) FROM Booking b
            WHERE b.bookingDate BETWEEN :startDate AND :endDate
              AND b.paymentStatus = com.example.football.enums.PaymentStatus.PAID
              AND b.status = com.example.football.enums.BookingStatus.COMPLETED
            """)
    BigDecimal calculateRevenueBetween(@Param("startDate") LocalDate startDate,
                                       @Param("endDate") LocalDate endDate);

    @Query("""
            SELECT COALESCE(SUM(b.paidAmount), 0) FROM Booking b
            JOIN b.field f
            WHERE f.createdBy.username = :ownerUsername
              AND b.bookingDate BETWEEN :startDate AND :endDate
              AND b.paymentStatus = com.example.football.enums.PaymentStatus.PAID
              AND b.status = com.example.football.enums.BookingStatus.COMPLETED
            """)
    BigDecimal calculateRevenueBetweenForOwner(@Param("startDate") LocalDate startDate,
                                               @Param("endDate") LocalDate endDate,
                                               @Param("ownerUsername") String ownerUsername);

    /**
     * Tính tổng số tiền bồi thường từ các đơn khách hủy/bỏ sân không hoàn tiền (FORFEITED).
     */
    @Query("""
            SELECT COALESCE(SUM(b.paidAmount), 0) FROM Booking b
            WHERE b.paymentStatus = com.example.football.enums.PaymentStatus.FORFEITED
            """)
    BigDecimal calculateTotalForfeitedRevenue();

    @Query("""
            SELECT COALESCE(SUM(b.paidAmount), 0) FROM Booking b
            JOIN b.field f
            WHERE f.createdBy.username = :ownerUsername
              AND b.paymentStatus = com.example.football.enums.PaymentStatus.FORFEITED
            """)
    BigDecimal calculateTotalForfeitedRevenueForOwner(@Param("ownerUsername") String ownerUsername);

    @Query("""
            SELECT b FROM Booking b
            JOIN FETCH b.field f
            JOIN FETCH b.timeSlot ts
            WHERE f.createdBy.username = :ownerUsername
              AND (:fieldId IS NULL OR f.id = :fieldId)
              AND b.status = com.example.football.enums.BookingStatus.COMPLETED
              AND b.bookingDate >= :fromDate
              AND b.bookingDate <= :toDate
            """)
    List<Booking> findCompletedBookingsForOwner(@Param("ownerUsername") String ownerUsername,
                                                @Param("fieldId") Long fieldId,
                                                @Param("fromDate") LocalDate fromDate,
                                                @Param("toDate") LocalDate toDate);

    long countByField_CreatedBy_Username(String ownerUsername);

    long countByField_CreatedBy_UsernameAndStatus(String ownerUsername, BookingStatus status);

    long countByStatus(BookingStatus status);

    boolean existsByPromotionCodeIgnoreCase(String promotionCode);

    boolean existsByTimeSlot_Id(Long timeSlotId);

    @Query("""
            SELECT b FROM Booking b
            JOIN FETCH b.field f
            JOIN FETCH b.timeSlot ts
            WHERE ts.id = :timeSlotId
              AND b.bookingDate >= :today
              AND b.status IN (
                  com.example.football.enums.BookingStatus.PENDING_PAYMENT,
                  com.example.football.enums.BookingStatus.CONFIRMED,
                  com.example.football.enums.BookingStatus.ARRIVED,
                  com.example.football.enums.BookingStatus.NO_SHOW_PENDING,
                  com.example.football.enums.BookingStatus.NO_SHOW,
                  com.example.football.enums.BookingStatus.COMPLETED
              )
              AND (b.status <> com.example.football.enums.BookingStatus.PENDING_PAYMENT
                   OR b.holdExpiresAt > :now)
            ORDER BY b.bookingDate ASC, b.slotStartTime ASC
            """)
    List<Booking> findUpcomingBookingsForTimeSlot(@Param("timeSlotId") Long timeSlotId,
                                                 @Param("today") LocalDate today,
                                                 @Param("now") LocalDateTime now);
}
