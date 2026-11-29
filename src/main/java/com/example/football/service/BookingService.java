package com.example.football.service;

import com.example.football.entity.*;
import com.example.football.enums.*;
import com.example.football.exception.SlotAlreadyBookedException;
import com.example.football.form.CounterBookingForm;
import com.example.football.form.CustomerBookingForm;
import com.example.football.form.PromotionPreviewResult;
import com.example.football.integration.mail.EmailOtpService;
import com.example.football.integration.mail.VnPhoneUtils;
import com.example.football.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

@Service
@RequiredArgsConstructor
@Slf4j
public class BookingService {

    private final BookingRepository bookingRepository;
    private final FootballFieldRepository fieldRepository;
    private final TimeSlotRepository timeSlotRepository;
    private final FieldMaintenanceLogRepository maintenanceLogRepository;
    private final UserRepository userRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final BookingStatusHistoryRepository bookingStatusHistoryRepository;
    private final EmailOtpService emailOtpService;
    private final AuditLogService auditLogService;
    private final PromotionService promotionService;
    private final FieldPricingService fieldPricingService;

    @Value("${booking.hold-minutes:10}")
    private int holdMinutes;

    /**
     * Lấy danh sách ID các khung giờ đang bị khóa (do đã có đơn PENDING_PAYMENT / CONFIRMED / COMPLETED
     * hoặc do Chủ sân khóa bảo trì theo ngày/ca trong bảng field_maintenance_logs).
     */
    @Transactional(readOnly = true)
    public List<Long> getBookedTimeSlotIds(Long fieldId, LocalDate bookingDate) {
        Set<Long> lockedIds = new HashSet<>(bookingRepository.findLockedTimeSlotIds(
                fieldId, bookingDate, LocalDateTime.now(PromotionService.VN_ZONE)));
        List<Booking> activeBookings = bookingRepository.findActiveBookingsForFieldAndDate(
                fieldId, bookingDate, LocalDateTime.now(PromotionService.VN_ZONE));
        if (!activeBookings.isEmpty()) {
            List<TimeSlot> timeSlots = timeSlotRepository.findAll();
            for (TimeSlot slot : timeSlots) {
                if (activeBookings.stream().anyMatch(booking -> overlaps(
                        slot.getStartTime(), slot.getEndTime(),
                        booking.getEffectiveSlotStartTime(), booking.getEffectiveSlotEndTime()))) {
                    lockedIds.add(slot.getId());
                }
            }
        }

        List<FieldMaintenanceLog> maintLogs = maintenanceLogRepository.findByFieldIdAndDate(fieldId, bookingDate);
        if (!maintLogs.isEmpty()) {
            boolean fullDayLocked = maintLogs.stream().anyMatch(m -> m.getTimeSlot() == null);
            if (fullDayLocked) {
                timeSlotRepository.findAll().forEach(ts -> lockedIds.add(ts.getId()));
            } else {
                maintLogs.forEach(m -> {
                    if (m.getTimeSlot() != null) {
                        lockedIds.add(m.getTimeSlot().getId());
                    }
                });
            }
        }
        return new ArrayList<>(lockedIds);
    }

    /**
     * Luồng 1: Khách hàng đặt sân trực tuyến (ONLINE_CUSTOMER) - Bắt buộc thanh toán 100% qua VNPay.
     * - Kiểm tra chống giữ chỗ ảo: Mỗi tài khoản chỉ được phép có tối đa 1 đơn PENDING_PAYMENT chưa hết hạn.
     * - Giữ chỗ tối đa 10 phút (holdExpiresAt = now + 10 minutes).
     * - Khóa bi quan PESSIMISTIC_WRITE chống trùng lịch tuyệt đối.
     */
    @Transactional
    public PaymentTransaction createOnlineCustomerBooking(CustomerBookingForm form, String currentUsername) {
        if (form.getBookingDate().isBefore(LocalDate.now(PromotionService.VN_ZONE))) {
            throw new IllegalArgumentException("Không thể đặt sân cho ngày trong quá khứ!");
        }

        User user = userRepository.findByUsername(currentUsername)
                .orElseThrow(() -> new IllegalArgumentException("Tài khoản người dùng không hợp lệ!"));

        if (!user.isEnabled() || user.isCurrentlyLocked()) {
            throw new IllegalStateException("Tài khoản của bạn đang bị khóa do giữ chỗ quá hạn nhiều lần!");
        }

        // Quy tắc 3: Mỗi tài khoản chỉ được phép có tối đa 1 đơn đang PENDING_PAYMENT tại một thời điểm
        LocalDateTime now = LocalDateTime.now(PromotionService.VN_ZONE);
        long activePendingCount = bookingRepository.countActivePendingBookingsByUser(user.getId(), now);
        if (activePendingCount >= 1) {
            throw new IllegalStateException(
                    "Bạn đang có 1 đơn đặt sân giữ chỗ chờ thanh toán! Vui lòng hoàn tất thanh toán đơn đó hoặc đợi hết 10 phút trước khi tạo đơn mới.");
        }

        // Khóa dòng sân bóng (PESSIMISTIC_WRITE)
        FootballField field = fieldRepository.findByIdWithLock(form.getFieldId())
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy sân bóng!"));

        if (field.getStatus() != FieldStatus.ACTIVE) {
            throw new IllegalStateException("Sân bóng '" + field.getName() + "' hiện đang ngừng khai thác!");
        }

        TimeSlot timeSlot = timeSlotRepository.findById(form.getTimeSlotId())
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy khung giờ đá!"));
        if (form.getBookingDate().equals(now.toLocalDate())
                && !LocalDateTime.of(form.getBookingDate(), timeSlot.getStartTime()).isAfter(now)) {
            throw new IllegalArgumentException("Không thể đặt khung giờ đã bắt đầu hoặc đã qua.");
        }

        if (!timeSlot.isActive()) {
            throw new IllegalStateException("Khung giờ này hiện đang tạm ngưng phục vụ!");
        }

        // Kiểm tra lịch bảo trì theo ngày/ca
        List<Long> lockedSlots = getBookedTimeSlotIds(field.getId(), form.getBookingDate());
        if (lockedSlots.contains(timeSlot.getId())) {
            throw new SlotAlreadyBookedException("Khung giờ này vừa có người đặt hoặc đang khóa bảo trì! Vui lòng chọn khung giờ khác.");
        }

        // Khóa bi quan trên bảng bookings
        List<Booking> conflictingBookings = bookingRepository.findActiveBookingsForFieldAndDateWithLock(
                        field.getId(), form.getBookingDate(), now).stream()
                .filter(booking -> overlaps(timeSlot.getStartTime(), timeSlot.getEndTime(),
                        booking.getEffectiveSlotStartTime(), booking.getEffectiveSlotEndTime()))
                .toList();
        if (!conflictingBookings.isEmpty()) {
            throw new SlotAlreadyBookedException("Khung giờ này vừa có người đặt! Vui lòng chọn khung giờ khác.");
        }

        BigDecimal fieldPrice = fieldPricingService.getPriceForDate(field, form.getBookingDate());
        BigDecimal extraFee = timeSlot.getPeakHourExtraFee() != null ? timeSlot.getPeakHourExtraFee() : BigDecimal.ZERO;
        BigDecimal originalAmount = fieldPrice.add(extraFee);
        BigDecimal discountAmount = BigDecimal.ZERO;
        Integer promotionVersion = null;
        String promotionCode = null;
        BigDecimal totalPrice = originalAmount;
        if (form.getPromoCode() != null && !form.getPromoCode().isBlank()) {
            PromotionPreviewResult preview =
                    promotionService.previewPromotion(field.getId(), form.getBookingDate(),
                            timeSlot.getStartTime(), timeSlot.getEndTime(), form.getPromoCode(), user);
            if (!preview.isApplicable()) {
                throw new IllegalArgumentException(preview.getMessage());
            }
            discountAmount = preview.getDiscountAmount();
            promotionVersion = preview.getPromotionVersion();
            promotionCode = preview.getCode();
            totalPrice = originalAmount.subtract(discountAmount).max(BigDecimal.ONE);
        }
        Booking booking = Booking.builder()
                .bookingCode(generateUniqueBookingCode())
                .user(user)
                .customerName(user.getFullName())
                .customerPhone(user.getPhone())
                .customerEmail(user.getEmail())
                .bookingSource(BookingSource.ONLINE_CUSTOMER)
                .field(field)
                .timeSlot(timeSlot)
                .bookingDate(form.getBookingDate())
                .fieldPrice(fieldPrice)
                .extraFee(extraFee)
                .totalPrice(totalPrice)
                .originalAmount(originalAmount)
                .promotionCode(promotionCode)
                .promotionVersion(promotionVersion)
                .discountAmount(discountAmount)
                .paidAmount(BigDecimal.ZERO)
                .status(BookingStatus.PENDING_PAYMENT)
                .paymentStatus(PaymentStatus.UNPAID)
                .note(form.getNote() != null ? form.getNote().trim() : null)
                .holdExpiresAt(now.plusMinutes(holdMinutes))
                .build();

        Booking savedBooking = bookingRepository.save(booking);
        recordStatusChange(savedBooking, null, BookingStatus.PENDING_PAYMENT, currentUsername,
                "Khách tạo đơn trực tuyến, chờ thanh toán trong 10 phút.");
        if (promotionCode != null) {
            PromotionPreviewResult reservedPromotion = promotionService.reserveForBooking(field.getId(), form.getBookingDate(),
                    timeSlot.getStartTime(), timeSlot.getEndTime(), promotionCode, user, savedBooking);
            savedBooking.setOriginalAmount(reservedPromotion.getOriginalAmount());
            savedBooking.setPromotionCode(reservedPromotion.getCode());
            savedBooking.setPromotionVersion(reservedPromotion.getPromotionVersion());
            savedBooking.setDiscountAmount(reservedPromotion.getDiscountAmount());
            savedBooking.setTotalPrice(reservedPromotion.getTotalAmount());
            totalPrice = reservedPromotion.getTotalAmount();
            bookingRepository.save(savedBooking);
        }

        String txnRef = savedBooking.getBookingCode() + "-T" + (System.currentTimeMillis() % 10000);
        PaymentChannel channel = form.getPaymentChannel() != null ? form.getPaymentChannel() : PaymentChannel.VNPAY;

        PaymentTransaction paymentTx = PaymentTransaction.builder()
                .booking(savedBooking)
                .txnRef(txnRef)
                .paymentChannel(channel)
                .amount(totalPrice)
                .status(TransactionStatus.PENDING)
                .build();

        PaymentTransaction savedTx = paymentTransactionRepository.save(paymentTx);

        log.info("[ONLINE BOOKING 100%] Tạo đơn giữ chỗ 10p mã={}, User='{}', Sân='{}', Ngày={}, Ca='{}', Tổng tiền 100%={}",
                savedBooking.getBookingCode(), currentUsername, field.getName(),
                savedBooking.getBookingDate(), timeSlot.getSlotName(), totalPrice);

        return savedTx;
    }

    /**
     * Luồng 2: Chủ sân đặt tại quầy, chỉ xác nhận đơn sau khi đã chọn phương thức và xác nhận thu tiền.
     */
    @Transactional
    public Booking createCounterBookingByOwner(CounterBookingForm form, String ownerUsername) {
        if (!form.isPaymentConfirmed()) {
            throw new IllegalStateException("Vui lòng xác nhận đã thu tiền trước khi lưu đơn tại quầy.");
        }
        if (form.getPaymentChannel() != PaymentChannel.CASH_AT_COUNTER
                && form.getPaymentChannel() != PaymentChannel.VIETQR) {
            throw new IllegalArgumentException("Vui lòng chọn Tiền mặt hoặc Chuyển khoản.");
        }
        if (form.getBookingDate().isBefore(LocalDate.now(PromotionService.VN_ZONE))) {
            throw new IllegalArgumentException("Không thể đặt sân cho ngày trong quá khứ!");
        }

        User owner = userRepository.findByUsername(ownerUsername)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy tài khoản Chủ sân!"));

        FootballField field = fieldRepository.findByIdWithLock(form.getFieldId())
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy sân bóng!"));

        if (field.getStatus() != FieldStatus.ACTIVE) {
            throw new IllegalStateException("Sân bóng '" + field.getName() + "' hiện không ở trạng thái hoạt động!");
        }

        TimeSlot timeSlot = timeSlotRepository.findById(form.getTimeSlotId())
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy khung giờ đá!"));
        LocalDateTime now = LocalDateTime.now(PromotionService.VN_ZONE);
        if (form.getBookingDate().equals(now.toLocalDate())
                && !LocalDateTime.of(form.getBookingDate(), timeSlot.getStartTime()).isAfter(now)) {
            throw new IllegalArgumentException("Không thể đặt khung giờ đã bắt đầu hoặc đã qua.");
        }

        if (!timeSlot.isActive()) {
            throw new IllegalStateException("Khung giờ này hiện đang tạm ngưng phục vụ!");
        }
        if (getBookedTimeSlotIds(field.getId(), form.getBookingDate()).contains(timeSlot.getId())) {
            throw new SlotAlreadyBookedException("Khung giờ này đang bị tạm khóa! Vui lòng chọn ca khác.");
        }

        List<Booking> conflictingBookings = bookingRepository.findActiveBookingsForFieldAndDateWithLock(
                        field.getId(), form.getBookingDate(), now).stream()
                .filter(booking -> overlaps(timeSlot.getStartTime(), timeSlot.getEndTime(),
                        booking.getEffectiveSlotStartTime(), booking.getEffectiveSlotEndTime()))
                .toList();
        if (!conflictingBookings.isEmpty()) {
            throw new SlotAlreadyBookedException("Khung giờ này đã có người đặt hoặc đang giữ chỗ! Vui lòng chọn ca khác.");
        }

        BigDecimal fieldPrice = fieldPricingService.getPriceForDate(field, form.getBookingDate());
        BigDecimal extraFee = timeSlot.getPeakHourExtraFee() != null ? timeSlot.getPeakHourExtraFee() : BigDecimal.ZERO;
        BigDecimal totalPrice = fieldPrice.add(extraFee);
        Booking booking = Booking.builder()
                .bookingCode(generateUniqueBookingCode())
                .user(null) // Khách vãng lai đặt tại quầy
                .customerName(form.getCustomerName().trim())
                .customerPhone(VnPhoneUtils.normalize(form.getCustomerPhone()))
                .customerEmail(form.getCustomerEmail() != null && !form.getCustomerEmail().isBlank()
                        ? form.getCustomerEmail().trim() : null)
                .bookingSource(BookingSource.COUNTER_OWNER)
                .field(field)
                .timeSlot(timeSlot)
                .bookingDate(form.getBookingDate())
                .fieldPrice(fieldPrice)
                .extraFee(extraFee)
                .totalPrice(totalPrice)
                .originalAmount(totalPrice)
                .discountAmount(BigDecimal.ZERO)
                .paidAmount(totalPrice)
                .status(BookingStatus.CONFIRMED)
                .paymentStatus(PaymentStatus.PAID)
                .note(form.getNote() != null && !form.getNote().isBlank()
                        ? "[Đặt tại quầy] " + form.getNote().trim() : null)
                .holdExpiresAt(now.plusMinutes(holdMinutes))
                .createdByOwner(owner)
                .build();

        Booking savedBooking = bookingRepository.save(booking);
        recordStatusChange(savedBooking, null, BookingStatus.CONFIRMED, ownerUsername,
                "Đặt tại quầy, đã xác nhận thu tiền bằng " + form.getPaymentChannel().getDisplayName() + ".");

        PaymentTransaction counterPayment = PaymentTransaction.builder()
                .booking(savedBooking)
                .recordedBy(owner)
                .txnRef(savedBooking.getBookingCode() + "-COUNTER")
                .providerTxnNo(form.getPaymentChannel() == PaymentChannel.CASH_AT_COUNTER
                        ? "CASH-" + System.currentTimeMillis() : "VIETQR-" + System.currentTimeMillis())
                .paymentChannel(form.getPaymentChannel())
                .amount(totalPrice)
                .bankCode(form.getPaymentChannel() == PaymentChannel.CASH_AT_COUNTER ? "CASH" : "VIETQR")
                .responseCode("00")
                .status(TransactionStatus.SUCCESS)
                .paidAt(now)
                .build();
        paymentTransactionRepository.save(counterPayment);

        log.info("[COUNTER BOOKING 100%] Chủ sân '{}' tạo đơn tại quầy mã={}, Khách='{}', phương thức={}, Đã thu={}",
                ownerUsername, savedBooking.getBookingCode(), savedBooking.getCustomerName(),
                form.getPaymentChannel(), totalPrice);

        return savedBooking;
    }

    @Transactional(readOnly = true)
    public BigDecimal previewCounterBookingTotal(Long fieldId, LocalDate bookingDate, Long timeSlotId) {
        if (bookingDate == null || bookingDate.isBefore(LocalDate.now(PromotionService.VN_ZONE))) {
            throw new IllegalArgumentException("Ngày đá không hợp lệ.");
        }
        FootballField field = fieldRepository.findById(fieldId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy sân bóng!"));
        if (field.getStatus() != FieldStatus.ACTIVE) {
            throw new IllegalStateException("Sân bóng hiện không hoạt động.");
        }
        TimeSlot slot = timeSlotRepository.findById(timeSlotId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy ca đá."));
        if (!slot.isActive()) {
            throw new IllegalStateException("Ca đá hiện đang tắt.");
        }
        BigDecimal basePrice = fieldPricingService.getPriceForDate(field, bookingDate);
        BigDecimal extraFee = slot.getPeakHourExtraFee() == null ? BigDecimal.ZERO : slot.getPeakHourExtraFee();
        return basePrice.add(extraFee);
    }

    /**
     * Xem chi tiết đơn đặt sân có kiểm tra chính chủ (CHỐNG IDOR).
     */
    @Transactional(readOnly = true)
    public Booking getBookingForUserCheckingOwnership(Long bookingId, String currentUsername, String clientIp) {
        Booking booking = bookingRepository.findByIdWithDetails(bookingId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn đặt sân!"));

        User currentUser = userRepository.findByUsername(currentUsername)
                .orElseThrow(() -> new AccessDeniedException("Tài khoản không hợp lệ!"));

        if (currentUser.getRole() != Role.ROLE_OWNER) {
            if (booking.getUser() == null || !booking.getUser().getUsername().equals(currentUsername)) {
                auditLogService.logSecurityEvent(
                        currentUser.getId(),
                        currentUsername,
                        SecurityEventType.IDOR_ATTEMPT_BLOCKED,
                        "/booking/result/" + bookingId,
                        clientIp,
                        "Khách hàng cố tình xem đơn đặt sân ID=" + bookingId + " của người khác!"
                );
                throw new AccessDeniedException("Bạn không có quyền thao tác trên đơn đặt sân của người khác!");
            }
        }

        return booking;
    }

    /**
     * Tạo mới giao dịch thanh toán VNPay cho đơn đang ở trạng thái PENDING_PAYMENT (chưa quá hạn 10 phút).
     */
    @Transactional(noRollbackFor = IllegalStateException.class)
    public PaymentTransaction createRetryPaymentTransaction(Long bookingId, String currentUsername, String clientIp) {
        Booking booking = bookingRepository.findByIdWithDetailsAndLock(bookingId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn đặt sân!"));
        User currentUser = userRepository.findByUsername(currentUsername)
                .orElseThrow(() -> new AccessDeniedException("Tài khoản không hợp lệ!"));
        if (currentUser.getRole() != Role.ROLE_OWNER
                && (booking.getUser() == null || !booking.getUser().getUsername().equals(currentUsername))) {
            auditLogService.logSecurityEvent(currentUser.getId(), currentUsername,
                    SecurityEventType.IDOR_ATTEMPT_BLOCKED, "/booking/pay/" + bookingId, clientIp,
                    "Khách hàng cố tình thanh toán lại đơn đặt sân ID=" + bookingId + " của người khác!");
            throw new AccessDeniedException("Bạn không có quyền thao tác trên đơn đặt sân của người khác!");
        }
        if (booking.getStatus() != BookingStatus.PENDING_PAYMENT) {
            throw new IllegalStateException("Đơn đặt sân này không còn ở trạng thái chờ thanh toán!");
        }
        if (booking.getHoldExpiresAt() != null
                && !booking.getHoldExpiresAt().isAfter(LocalDateTime.now(PromotionService.VN_ZONE))) {
            promotionService.releaseReservation(bookingId);
            BookingStatus previousStatus = booking.getStatus();
            booking.setStatus(BookingStatus.EXPIRED_UNPAID);
            booking.setPaymentStatus(PaymentStatus.UNPAID);
            bookingRepository.save(booking);
            recordStatusChange(booking, previousStatus, BookingStatus.EXPIRED_UNPAID,
                    "SYSTEM", "Đơn hết hạn giữ chỗ sau 10 phút.");
            throw new IllegalStateException("Đơn đặt sân đã quá hạn giữ chỗ 10 phút, vui lòng đặt lại!");
        }

        String txnRef = booking.getBookingCode() + "-T" + (System.currentTimeMillis() % 10000);
        PaymentTransaction paymentTx = PaymentTransaction.builder()
                .booking(booking)
                .txnRef(txnRef)
                .paymentChannel(PaymentChannel.VNPAY)
                .amount(booking.getTotalPrice())
                .status(TransactionStatus.PENDING)
                .build();
        return paymentTransactionRepository.save(paymentTx);
    }

    /**
     * Luồng 4: Khách hàng bấm hủy đơn (STRICT NON-REFUNDABLE - KHÔNG HOÀN TIỀN DƯỚI MỌI HÌNH THỨC).
     * - Nếu đơn đã CONFIRMED (đã trả 100%):
     *   + Đổi status -> CANCELLED_NO_REFUND (cột active_slot_lock tự động về NULL -> mở khóa sân ngay lập tức).
     *   + Đổi paymentStatus -> FORFEITED (Khách mất 100% tiền đã trả, giữ nguyên paidAmount trong doanh thu Chủ sân).
     * - Nếu đơn đang PENDING_PAYMENT (chưa trả tiền):
     *   + Đổi status -> CANCELLED_NO_REFUND, paymentStatus -> UNPAID.
     */
    @Transactional
    public void cancelBookingByCustomer(Long bookingId, String currentUsername, String cancelReason, String clientIp) {
        Booking booking = bookingRepository.findByIdWithDetailsAndLock(bookingId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn đặt sân!"));

        User currentUser = userRepository.findByUsername(currentUsername)
                .orElseThrow(() -> new AccessDeniedException("Tài khoản không hợp lệ!"));

        // CHỐT CHẶN CHỐNG IDOR BẮT BUỘC
        if (booking.getUser() == null || !booking.getUser().getUsername().equals(currentUsername)) {
            auditLogService.logSecurityEvent(
                    currentUser.getId(),
                    currentUsername,
                    SecurityEventType.IDOR_ATTEMPT_BLOCKED,
                    "/booking/cancel/" + bookingId,
                    clientIp,
                    "Khách hàng cố tình hủy đơn đặt sân ID=" + bookingId + " của người khác!"
            );
            throw new AccessDeniedException("Bạn không có quyền thao tác trên đơn đặt sân của người khác!");
        }

        if (booking.getStatus() != BookingStatus.CONFIRMED && booking.getStatus() != BookingStatus.PENDING_PAYMENT) {
            throw new IllegalStateException("Đơn đặt sân này không ở trạng thái có thể hủy!");
        }
        ensureBeforeBookingStart(booking, "Không thể hủy đơn sau khi ca đá đã bắt đầu.");

        boolean wasConfirmedAndPaid = (booking.getStatus() == BookingStatus.CONFIRMED
                && booking.getPaymentStatus() == PaymentStatus.PAID);

        BookingStatus previousStatus = booking.getStatus();
        booking.setStatus(BookingStatus.CANCELLED_NO_REFUND);
        if (wasConfirmedAndPaid) {
            booking.setPaymentStatus(PaymentStatus.FORFEITED);
        }
        booking.setCancelledBy(currentUser);
        booking.setCancelReason(cancelReason != null && !cancelReason.isBlank()
                ? cancelReason.trim()
                : "Khách hàng chủ động hủy đơn.");

        bookingRepository.save(booking);
        recordStatusChange(booking, previousStatus, booking.getStatus(), currentUsername, booking.getCancelReason());
        promotionService.releaseReservation(bookingId);
        log.info("[CUSTOMER CANCEL] Đơn {} đã chuyển sang CANCELLED_NO_REFUND, paymentStatus={}",
                booking.getBookingCode(), booking.getPaymentStatus());
    }

    /**
     * Owner transitions only support completing, marking no-show, and cancellation.
     */
    @Transactional
    public void updateBookingStatusByOwner(Long bookingId, BookingStatus newStatus, String ownerUsername) {
        updateBookingStatusByOwner(bookingId, newStatus, ownerUsername, null);
    }

    @Transactional
    public void updateBookingStatusByOwner(Long bookingId, BookingStatus newStatus, String ownerUsername, String customReason) {
        Booking booking = bookingRepository.findByIdWithDetailsAndLock(bookingId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn đặt sân!"));
        User owner = userRepository.findByUsername(ownerUsername)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy tài khoản Chủ sân!"));
        BookingStatus previousStatus = booking.getStatus();
        LocalDateTime now = LocalDateTime.now(PromotionService.VN_ZONE);

        if (newStatus == BookingStatus.COMPLETED) {
            if (booking.getPaymentStatus() != PaymentStatus.PAID) {
                throw new IllegalStateException("Không thể hoàn thành đơn chưa thanh toán.");
            }
            if (previousStatus != BookingStatus.CONFIRMED && previousStatus != BookingStatus.ARRIVED) {
                throw new IllegalStateException("Trạng thái đơn hiện tại không thể chuyển sang Hoàn thành.");
            }
            LocalDateTime slotEnd = LocalDateTime.of(booking.getBookingDate(), booking.getEffectiveSlotEndTime());
            if (now.isBefore(slotEnd)) {
                throw new IllegalStateException("Chỉ có thể hoàn thành đơn sau khi hết giờ thuê.");
            }
        } else if (newStatus == BookingStatus.NO_SHOW) {
            if (previousStatus != BookingStatus.NO_SHOW_PENDING && previousStatus != BookingStatus.CONFIRMED) {
                throw new IllegalStateException("Chỉ có thể xác nhận vắng mặt cho đơn đang chờ xác nhận.");
            }
            LocalDateTime noShowEligibleAt = LocalDateTime.of(
                    booking.getBookingDate(), booking.getEffectiveSlotStartTime()).plusMinutes(20);
            if (now.isBefore(noShowEligibleAt)) {
                throw new IllegalStateException("Chỉ được xác nhận vắng mặt sau 20 phút kể từ giờ bắt đầu ca.");
            }
            if (booking.getPaymentStatus() == PaymentStatus.PAID) {
                booking.setPaymentStatus(PaymentStatus.FORFEITED);
            }
            booking.setCancelReason(customReason != null && !customReason.isBlank()
                    ? customReason.trim() : "Khách vắng mặt sau 20 phút kể từ giờ bắt đầu ca.");
        } else if (newStatus == BookingStatus.CANCELLED_NO_REFUND) {
            if (previousStatus != BookingStatus.PENDING_PAYMENT && previousStatus != BookingStatus.CONFIRMED) {
                throw new IllegalStateException("Đơn đã kết thúc hoặc đã hủy, không thể hủy lại.");
            }
            ensureBeforeBookingStart(booking, "Không thể hủy đơn sau khi ca đá đã bắt đầu.");
            if (booking.getPaymentStatus() == PaymentStatus.PAID) {
                booking.setPaymentStatus(PaymentStatus.FORFEITED);
            }
            booking.setCancelledBy(owner);
            booking.setCancelReason(customReason != null && !customReason.isBlank()
                    ? customReason.trim() : "Chủ sân hủy đơn.");
        } else {
            throw new IllegalArgumentException("Chuyển trạng thái đơn không được hỗ trợ.");
        }

        booking.setStatus(newStatus);
        bookingRepository.save(booking);
        recordStatusChange(booking, previousStatus, newStatus, ownerUsername,
                booking.getCancelReason() == null ? "Chủ sân cập nhật trạng thái." : booking.getCancelReason());
        if (newStatus == BookingStatus.CANCELLED_NO_REFUND) {
            promotionService.releaseReservation(bookingId);
        }
        log.info("[OWNER UPDATE BOOKING] Chủ sân '{}' cập nhật đơn {} -> status={}, paymentStatus={}",
                ownerUsername, booking.getBookingCode(), newStatus, booking.getPaymentStatus());
    }

    @Transactional
    public void markBookingArrived(Long bookingId, String ownerUsername) {
        Booking booking = bookingRepository.findByIdWithDetailsAndLock(bookingId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn đặt sân!"));
        if (booking.getPaymentStatus() != PaymentStatus.PAID) {
            throw new IllegalStateException("Chỉ có thể xác nhận khách đến sân sau khi đơn đã thanh toán.");
        }
        if (booking.getStatus() != BookingStatus.CONFIRMED
                && booking.getStatus() != BookingStatus.NO_SHOW_PENDING) {
            throw new IllegalStateException("Trạng thái đơn hiện tại không thể xác nhận khách đã đến.");
        }
        LocalDateTime now = LocalDateTime.now(PromotionService.VN_ZONE);
        LocalDateTime slotStart = LocalDateTime.of(booking.getBookingDate(), booking.getEffectiveSlotStartTime());
        LocalDateTime slotEnd = LocalDateTime.of(booking.getBookingDate(), booking.getEffectiveSlotEndTime());
        if (!now.isBefore(slotEnd)) {
            throw new IllegalStateException("Không thể xác nhận khách đến sau khi ca thuê đã kết thúc.");
        }
        if (booking.getStatus() == BookingStatus.NO_SHOW_PENDING
                && !now.isBefore(slotStart.plusMinutes(20))) {
            throw new IllegalStateException("Đã quá 20 phút từ giờ bắt đầu, đơn được xử lý là vắng mặt.");
        }
        BookingStatus previousStatus = booking.getStatus();
        booking.setStatus(BookingStatus.ARRIVED);
        bookingRepository.save(booking);
        recordStatusChange(booking, previousStatus, BookingStatus.ARRIVED, ownerUsername, "Chủ sân xác nhận khách đã đến.");
    }

    @Transactional
    public void cancelBookingDueToIncident(Long bookingId, String ownerUsername, String incidentReason) {
        Booking booking = bookingRepository.findByIdWithDetailsAndLock(bookingId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn đặt sân!"));
        if (booking.getStatus() == BookingStatus.COMPLETED
                || booking.getStatus() == BookingStatus.NO_SHOW
                || booking.getStatus() == BookingStatus.NO_SHOW_COMPLETE
                || booking.getStatus() == BookingStatus.EXPIRED_UNPAID
                || booking.getStatus() == BookingStatus.CANCELLED_NO_REFUND
                || booking.getStatus() == BookingStatus.CANCELLED_REFUND_PENDING
                || booking.getStatus() == BookingStatus.CANCELLED_REFUNDED) {
            throw new IllegalStateException("Đơn đã kết thúc hoặc đã hủy, không thể hủy lại do sự cố.");
        }
        User owner = userRepository.findByUsername(ownerUsername)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy tài khoản Chủ sân!"));
        String reason = incidentReason == null ? "" : incidentReason.trim();
        if (reason.isBlank() || reason.length() > 255) {
            throw new IllegalArgumentException("Vui lòng nhập lý do hủy do sự cố (tối đa 255 ký tự).");
        }

        BookingStatus previousStatus = booking.getStatus();
        BigDecimal refundAmount = booking.getPaidAmount() == null ? BigDecimal.ZERO : booking.getPaidAmount();
        if (booking.getPaymentStatus() == PaymentStatus.PAID && refundAmount.signum() > 0) {
            if (paymentTransactionRepository.existsByBooking_IdAndTransactionTypeAndStatus(
                    bookingId, PaymentTransactionType.REFUND, TransactionStatus.SUCCESS)) {
                throw new IllegalStateException("Đơn này đã có giao dịch hoàn tiền, không thể ghi nhận lần nữa.");
            }
            PaymentTransaction originalPayment = paymentTransactionRepository.findByBookingId(bookingId).stream()
                    .filter(tx -> tx.getTransactionType() == PaymentTransactionType.PAYMENT
                            && tx.getStatus() == TransactionStatus.SUCCESS)
                    .findFirst().orElse(null);
            PaymentChannel originalChannel = originalPayment == null
                    ? PaymentChannel.CASH_AT_COUNTER : originalPayment.getPaymentChannel();
            paymentTransactionRepository.save(PaymentTransaction.builder()
                    .booking(booking)
                    .originalTransaction(originalPayment)
                    .txnRef(booking.getBookingCode() + "-REFUND")
                    .providerTxnNo("INCIDENT-REFUND-" + System.currentTimeMillis())
                    .paymentChannel(originalChannel)
                    .transactionType(PaymentTransactionType.REFUND)
                    .amount(refundAmount)
                    .bankCode("INCIDENT")
                    .responseCode("100_PERCENT")
                    .status(TransactionStatus.PENDING)
                    .build());
            booking.setPaymentStatus(PaymentStatus.REFUND_PENDING);
            booking.setStatus(BookingStatus.CANCELLED_REFUND_PENDING);
        } else {
            booking.setPaymentStatus(PaymentStatus.UNPAID);
            booking.setStatus(BookingStatus.CANCELLED_NO_REFUND);
        }
        booking.setCancelledBy(owner);
        booking.setCancelReason(reason);
        bookingRepository.save(booking);
        recordStatusChange(booking, previousStatus, booking.getStatus(), ownerUsername, reason);
        promotionService.releaseReservation(bookingId);
    }

    /**
     * Xử lý kết quả trả về từ cổng thanh toán VNPay Sandbox (100% giá trị đơn).
     */
    @Transactional
    public Booking processVnPayCallback(Map<String, String> vnpParams) {
        String txnRef = vnpParams.get("vnp_TxnRef");
        String responseCode = vnpParams.get("vnp_ResponseCode");
        String providerTxnNo = vnpParams.getOrDefault("vnp_TransactionNo", "VNP-" + System.currentTimeMillis());
        String bankCode = vnpParams.getOrDefault("vnp_BankCode", "NCB");
        String secureHash = vnpParams.get("vnp_SecureHash");

        PaymentTransaction tx = paymentTransactionRepository.findByTxnRefWithBooking(txnRef)
                .orElseGet(() -> {
                    // Fallback nếu vnp_TxnRef truyền thẳng mã bookingCode
                    Booking b = bookingRepository.findByBookingCode(txnRef)
                            .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy giao dịch với mã tham chiếu: " + txnRef));
                    return PaymentTransaction.builder()
                            .booking(b)
                            .txnRef(txnRef)
                            .paymentChannel(PaymentChannel.VNPAY)
                            .amount(b.getTotalPrice())
                            .status(TransactionStatus.PENDING)
                            .build();
                });

        Booking booking = bookingRepository.findByIdWithDetailsAndLock(tx.getBooking().getId())
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn đặt sân!"));
        tx.setBooking(booking);
        String amountParam = vnpParams.get("vnp_Amount");
        if (amountParam != null) {
            long expectedAmount = tx.getAmount().multiply(BigDecimal.valueOf(100)).longValueExact();
            if (!amountParam.equals(String.valueOf(expectedAmount))) {
                throw new IllegalArgumentException("Số tiền VNPay không khớp với giá trị giao dịch đã tạo");
            }
        }

        // Chống xử lý trùng lặp nếu đơn đã CONFIRMED
        if (booking.getStatus() == BookingStatus.CONFIRMED && booking.getPaymentStatus() == PaymentStatus.PAID) {
            if (tx.getStatus() == TransactionStatus.PENDING) {
                tx.setStatus(TransactionStatus.CANCELLED);
                tx.setResponseCode("DUP_PAID");
                paymentTransactionRepository.save(tx);
            }
            if (tx.getId() != null) {
                paymentTransactionRepository.closeOtherPendingPayments(booking.getId(), tx.getId(),
                        TransactionStatus.CANCELLED, "DUP_PAID");
            }
            return booking;
        }

        boolean holdExpired = booking.getHoldExpiresAt() != null
                && !booking.getHoldExpiresAt().isAfter(LocalDateTime.now(PromotionService.VN_ZONE));
        if (booking.getStatus() != BookingStatus.PENDING_PAYMENT || holdExpired) {
            if (booking.getStatus() == BookingStatus.PENDING_PAYMENT) {
                BookingStatus previousStatus = booking.getStatus();
                booking.setStatus(BookingStatus.EXPIRED_UNPAID);
                booking.setPaymentStatus(PaymentStatus.UNPAID);
                booking.setCancelReason("Đơn hết hạn giữ chỗ sau 10 phút trước khi nhận kết quả thanh toán VNPay.");
                bookingRepository.save(booking);
                recordStatusChange(booking, previousStatus, BookingStatus.EXPIRED_UNPAID,
                        "SYSTEM", booking.getCancelReason());
                promotionService.releaseReservation(booking.getId());
            }
            tx.setStatus(TransactionStatus.FAILED);
            tx.setResponseCode(responseCode);
            paymentTransactionRepository.save(tx);
            return booking;
        }

        boolean isSuccess = "00".equals(responseCode);

        tx.setProviderTxnNo(providerTxnNo);
        tx.setBankCode(bankCode);
        tx.setResponseCode(responseCode);
        tx.setSecureHash(secureHash);
        tx.setStatus(isSuccess ? TransactionStatus.SUCCESS : TransactionStatus.FAILED);
        if (isSuccess) {
            tx.setPaidAt(LocalDateTime.now(PromotionService.VN_ZONE));
        }
        paymentTransactionRepository.save(tx);

        if (isSuccess) {
            BookingStatus previousStatus = booking.getStatus();
            booking.setStatus(BookingStatus.CONFIRMED);
            booking.setPaymentStatus(PaymentStatus.PAID);
            booking.setPaidAmount(booking.getTotalPrice());
            Booking savedBooking = bookingRepository.save(booking);
            paymentTransactionRepository.closeOtherPendingPayments(booking.getId(), tx.getId(),
                    TransactionStatus.CANCELLED, "DUP_PAID");
            recordStatusChange(savedBooking, previousStatus, BookingStatus.CONFIRMED,
                    "VNPAY", "Thanh toán VNPay thành công.");
            promotionService.confirmReservation(savedBooking.getId());

            // Gửi Email biên lai xác nhận đặt sân 100%
            emailOtpService.sendBookingConfirmationEmailAsync(savedBooking);

            log.info("[VNPAY 100% SUCCESS] Đơn {} đã thanh toán 100% ({} VNĐ), mã GD VNPay={}",
                    savedBooking.getBookingCode(), savedBooking.getPaidAmount(), providerTxnNo);
            return savedBooking;
        } else {
            // Nếu khách bấm hủy ngay trên cổng VNPay -> Giải phóng khung giờ ngay lập tức
            BookingStatus previousStatus = booking.getStatus();
            booking.setStatus(BookingStatus.EXPIRED_UNPAID);
            booking.setPaymentStatus(PaymentStatus.UNPAID);
            booking.setCancelReason("Khách hủy giao dịch trên cổng VNPay (Mã lỗi: " + responseCode + ")");
            Booking savedBooking = bookingRepository.save(booking);
            recordStatusChange(savedBooking, previousStatus, BookingStatus.EXPIRED_UNPAID,
                    "VNPAY", booking.getCancelReason());
            promotionService.releaseReservation(savedBooking.getId());
            log.warn("[VNPAY FAILED/CANCELLED] Đơn {} không thanh toán thành công (ResponseCode={}), nhả khóa sân!",
                    savedBooking.getBookingCode(), responseCode);
            return savedBooking;
        }
    }

    @Transactional(readOnly = true)
    public List<Booking> getBookingsByUsername(String username) {
        return bookingRepository.findByUsernameWithDetails(username);
    }

    @Transactional(readOnly = true)
    public List<Booking> getBookingsForOwner(LocalDate date, BookingStatus status) {
        return getBookingsForOwner(date, status, null, null, null);
    }

    @Transactional(readOnly = true)
    public List<Booking> getBookingsForOwner(LocalDate date, BookingStatus status,
                                             Long fieldId, BookingSource source, String search) {
        String normalizedSearch = search == null || search.isBlank() ? null : search.trim();
        return bookingRepository.findForOwner(date, status, fieldId, source, normalizedSearch);
    }

    @Transactional(readOnly = true)
    public List<Booking> getBookingsForOwnerDashboard(String ownerUsername, LocalDate date, BookingStatus status) {
        return bookingRepository.findForOwnerDashboard(ownerUsername, date, status);
    }

    @Transactional(readOnly = true)
    public Booking getBookingForOwner(Long bookingId) {
        return bookingRepository.findByIdWithDetails(bookingId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn đặt sân!"));
    }

    @Transactional(readOnly = true)
    public List<BookingStatusHistory> getStatusHistory(Long bookingId) {
        return bookingStatusHistoryRepository.findByBooking_IdOrderByChangedAtDesc(bookingId);
    }

    @Transactional(readOnly = true)
    public List<PaymentTransaction> getPaymentHistory(Long bookingId) {
        return paymentTransactionRepository.findByBookingId(bookingId);
    }

    @Transactional(readOnly = true)
    public BigDecimal getDailyRevenue(LocalDate date) {
        return bookingRepository.calculateDailyRevenue(date);
    }

    @Transactional(readOnly = true)
    public BigDecimal getDailyRevenue(LocalDate date, String ownerUsername) {
        return bookingRepository.calculateDailyRevenueForOwner(date, ownerUsername);
    }

    @Transactional(readOnly = true)
    public BigDecimal getMonthlyRevenue(LocalDate dateInMonth) {
        LocalDate startOfMonth = dateInMonth.withDayOfMonth(1);
        LocalDate endOfMonth = dateInMonth.withDayOfMonth(dateInMonth.lengthOfMonth());
        return bookingRepository.calculateRevenueBetween(startOfMonth, endOfMonth);
    }

    @Transactional(readOnly = true)
    public BigDecimal getMonthlyRevenue(LocalDate dateInMonth, String ownerUsername) {
        LocalDate startOfMonth = dateInMonth.withDayOfMonth(1);
        LocalDate endOfMonth = dateInMonth.withDayOfMonth(dateInMonth.lengthOfMonth());
        return bookingRepository.calculateRevenueBetweenForOwner(startOfMonth, endOfMonth, ownerUsername);
    }

    @Transactional(readOnly = true)
    public BigDecimal getTotalForfeitedRevenue() {
        return bookingRepository.calculateTotalForfeitedRevenue();
    }

    @Transactional(readOnly = true)
    public BigDecimal getTotalForfeitedRevenue(String ownerUsername) {
        return bookingRepository.calculateTotalForfeitedRevenueForOwner(ownerUsername);
    }

    @Transactional(readOnly = true)
    public long countBookingsByStatus(BookingStatus status) {
        return bookingRepository.countByStatus(status);
    }

    @Transactional(readOnly = true)
    public long countBookingsByStatus(String ownerUsername, BookingStatus status) {
        return bookingRepository.countByField_CreatedBy_UsernameAndStatus(ownerUsername, status);
    }

    @Transactional(readOnly = true)
    public long countTotalBookings() {
        return bookingRepository.count();
    }

    @Transactional(readOnly = true)
    public long countTotalBookings(String ownerUsername) {
        return bookingRepository.countByField_CreatedBy_Username(ownerUsername);
    }

    private String generateUniqueBookingCode() {
        String datePart = LocalDate.now(PromotionService.VN_ZONE).format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        for (int attempt = 0; attempt < 10; attempt++) {
            int randomPart = ThreadLocalRandom.current().nextInt(1000, 9999);
            String candidate = "BK" + datePart + "-" + randomPart;
            if (bookingRepository.findByBookingCode(candidate).isEmpty()) {
                return candidate;
            }
        }
        return "BK" + System.currentTimeMillis();
    }

    private void ensureBeforeBookingStart(Booking booking, String errorMessage) {
        LocalDateTime start = LocalDateTime.of(booking.getBookingDate(), booking.getEffectiveSlotStartTime());
        if (!start.isAfter(LocalDateTime.now(PromotionService.VN_ZONE))) {
            throw new IllegalStateException(errorMessage);
        }
    }

    private void recordStatusChange(Booking booking,
                                    BookingStatus previousStatus,
                                    BookingStatus newStatus,
                                    String actorName,
                                    String reason) {
        bookingStatusHistoryRepository.save(BookingStatusHistory.builder()
                .booking(booking)
                .previousStatus(previousStatus)
                .newStatus(newStatus)
                .actorName(actorName == null || actorName.isBlank() ? "SYSTEM" : actorName)
                .reason(reason)
                .build());
    }

    private boolean overlaps(java.time.LocalTime firstStart, java.time.LocalTime firstEnd,
                             java.time.LocalTime secondStart, java.time.LocalTime secondEnd) {
        return firstStart.isBefore(secondEnd) && firstEnd.isAfter(secondStart);
    }
}
