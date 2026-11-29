package com.example.football.service;

import com.example.football.entity.Booking;
import com.example.football.entity.BookingStatusHistory;
import com.example.football.entity.User;
import com.example.football.enums.BookingStatus;
import com.example.football.enums.PaymentStatus;
import com.example.football.enums.SecurityEventType;
import com.example.football.repository.BookingRepository;
import com.example.football.repository.BookingStatusHistoryRepository;
import com.example.football.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * Tiến trình chạy ngầm mỗi 60 giây (@Scheduled):
 * - Tự động quét các đơn PENDING_PAYMENT đã quá hạn giữ chỗ 10 phút.
 * - Đổi trạng thái đơn sang EXPIRED_UNPAID -> Cột ảo active_slot_lock về NULL -> Nhả khóa sân ngay lập tức.
 * - Cộng +1 vào strike_count của User đó.
 * - Nếu strike_count >= 3 (tạo đơn giữ chỗ rồi bỏ ngang không thanh toán 3 lần),
 *   tự động khóa tài khoản (enabled = false, lock_until = +24 giờ) và ghi log ACCOUNT_LOCKED_STRIKES.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class BookingCleanupScheduler {

    private final BookingRepository bookingRepository;
    private final UserRepository userRepository;
    private final AuditLogService auditLogService;
    private final PromotionService promotionService;
    private final BookingStatusHistoryRepository bookingStatusHistoryRepository;

    @Value("${booking.max-strikes:3}")
    private int maxStrikes;

    @Value("${booking.strike-lock-hours:24}")
    private int strikeLockHours;

    @Scheduled(fixedDelay = 60_000)
    @Transactional
    public void cleanupExpiredPendingBookings() {
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        List<Booking> expiredBookings = bookingRepository.findExpiredPendingBookingsWithLock(now);

        if (expiredBookings.isEmpty()) {
            return;
        }

        for (Booking booking : expiredBookings) {
            booking.setStatus(BookingStatus.EXPIRED_UNPAID);
            booking.setPaymentStatus(PaymentStatus.UNPAID);
            booking.setCancelReason("Hệ thống tự động hết hạn giữ chỗ sau 10 phút chưa thanh toán.");
            bookingRepository.save(booking);
            recordStatusChange(booking, BookingStatus.PENDING_PAYMENT, BookingStatus.EXPIRED_UNPAID,
                    "Hệ thống tự động hết hạn giữ chỗ sau 10 phút.");
            promotionService.releaseReservation(booking.getId());

            User user = booking.getUser();
            if (user != null) {
                int newStrikes = user.getStrikeCount() + 1;
                user.setStrikeCount(newStrikes);

                auditLogService.logSecurityEvent(
                        user.getId(),
                        user.getUsername(),
                        SecurityEventType.SLOT_HOARDING_STRIKE,
                        "/booking/hold-expired/" + booking.getBookingCode(),
                        "SYSTEM_SCHEDULER",
                        "Đơn " + booking.getBookingCode() + " quá hạn 10 phút không thanh toán. Strike hiện tại: " + newStrikes + "/" + maxStrikes
                );

                if (newStrikes >= maxStrikes) {
                    user.setEnabled(false);
                    user.setLockUntil(now.plusHours(strikeLockHours));
                    auditLogService.logSecurityEvent(
                            user.getId(),
                            user.getUsername(),
                            SecurityEventType.ACCOUNT_LOCKED_STRIKES,
                            "/auth/login",
                            "SYSTEM_SCHEDULER",
                            "Khóa tài khoản '" + user.getUsername() + "' do bỏ cọc giữ chỗ ảo " + newStrikes + " lần liên tiếp!"
                    );
                    log.warn("[ANTI-HOARDING LOCK] Tài khoản '{}' đã bị khóa do vi phạm giữ chỗ ảo {} lần!",
                            user.getUsername(), newStrikes);
                }

                userRepository.save(user);
            }

            log.info("[AUTO EXPIRED 10M] Đã thu hồi khung giờ của đơn quá hạn {} (Sân: {}, Ngày: {}, Ca: {})",
                    booking.getBookingCode(),
                    booking.getField().getName(),
                    booking.getBookingDate(),
                    booking.getBookingSlotName());
        }
    }

    @Scheduled(fixedDelay = 30_000)
    @Transactional
    public void updateAttendanceAndCompletionStatuses() {
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));

        for (Booking booking : bookingRepository.findConfirmedBookingsDueForCheckIn(
                now.toLocalDate(), now.toLocalTime())) {
            BookingStatus previousStatus = booking.getStatus();
            booking.setStatus(BookingStatus.NO_SHOW_PENDING);
            bookingRepository.save(booking);
            recordStatusChange(booking, previousStatus, BookingStatus.NO_SHOW_PENDING,
                    "Đến giờ bắt đầu ca, chờ chủ sân xác nhận khách đã đến.");
        }

        LocalDateTime noShowCutoff = now.minusMinutes(20);
        for (Booking booking : bookingRepository.findNoShowBookingsPastGrace(
                noShowCutoff.toLocalDate(), noShowCutoff.toLocalTime())) {
            BookingStatus previousStatus = booking.getStatus();
            booking.setStatus(BookingStatus.NO_SHOW);
            if (booking.getPaymentStatus() == PaymentStatus.PAID) {
                booking.setPaymentStatus(PaymentStatus.FORFEITED);
            }
            booking.setCancelReason("Hệ thống ghi nhận vắng mặt sau 20 phút kể từ giờ bắt đầu ca.");
            bookingRepository.save(booking);
            recordStatusChange(booking, previousStatus, BookingStatus.NO_SHOW,
                    booking.getCancelReason());
        }

        for (Booking booking : bookingRepository.findArrivedBookingsPastEnd(
                now.toLocalDate(), now.toLocalTime())) {
            BookingStatus previousStatus = booking.getStatus();
            booking.setStatus(BookingStatus.COMPLETED);
            bookingRepository.save(booking);
            recordStatusChange(booking, previousStatus, BookingStatus.COMPLETED,
                    "Hệ thống tự động hoàn thành sau khi hết giờ thuê.");
        }

        for (Booking booking : bookingRepository.findNoShowBookingsPastEnd(
                now.toLocalDate(), now.toLocalTime())) {
            BookingStatus previousStatus = booking.getStatus();
            booking.setStatus(BookingStatus.NO_SHOW_COMPLETE);
            bookingRepository.save(booking);
            recordStatusChange(booking, previousStatus, BookingStatus.NO_SHOW_COMPLETE,
                    "Hết giờ thuê; giải phóng khóa ca sau khi khách vắng mặt.");
        }
    }

    private void recordStatusChange(Booking booking,
                                    BookingStatus previousStatus,
                                    BookingStatus newStatus,
                                    String reason) {
        bookingStatusHistoryRepository.save(BookingStatusHistory.builder()
                .booking(booking)
                .previousStatus(previousStatus)
                .newStatus(newStatus)
                .actorName("SYSTEM")
                .reason(reason)
                .build());
    }
}

