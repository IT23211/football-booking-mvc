package com.example.football.service;

import com.example.football.entity.*;
import com.example.football.enums.*;
import com.example.football.form.CustomerBookingForm;
import com.example.football.form.CounterBookingForm;
import com.example.football.form.PromotionPreviewResult;
import com.example.football.exception.SlotAlreadyBookedException;
import com.example.football.integration.mail.EmailOtpService;
import com.example.football.repository.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.*;
import java.util.List;
import java.util.Optional;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class BookingPromotionFlowTest {
    @Test
    void successfulPaymentClosesOtherPendingPaymentAttemptsForTheSameBooking() {
        BookingRepository bookingRepository = mock(BookingRepository.class);
        FootballFieldRepository fieldRepository = mock(FootballFieldRepository.class);
        TimeSlotRepository timeSlotRepository = mock(TimeSlotRepository.class);
        FieldMaintenanceLogRepository maintenanceRepository = mock(FieldMaintenanceLogRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        PaymentTransactionRepository paymentRepository = mock(PaymentTransactionRepository.class);
        BookingStatusHistoryRepository historyRepository = mock(BookingStatusHistoryRepository.class);
        EmailOtpService emailService = mock(EmailOtpService.class);
        AuditLogService auditLogService = mock(AuditLogService.class);
        PromotionService promotionService = mock(PromotionService.class);
        FieldPricingService fieldPricingService = mock(FieldPricingService.class);
        Booking booking = Booking.builder().id(15L).bookingCode("BK-15")
                .status(BookingStatus.PENDING_PAYMENT).paymentStatus(PaymentStatus.UNPAID)
                .holdExpiresAt(LocalDateTime.now(PromotionService.VN_ZONE).plusMinutes(5))
                .totalPrice(new BigDecimal("100000")).build();
        PaymentTransaction transaction = PaymentTransaction.builder().id(9L).booking(booking)
                .txnRef("TX-9").amount(new BigDecimal("100000"))
                .paymentChannel(PaymentChannel.VNPAY).status(TransactionStatus.PENDING).build();
        when(paymentRepository.findByTxnRefWithBooking("TX-9")).thenReturn(Optional.of(transaction));
        when(bookingRepository.findByIdWithDetailsAndLock(15L)).thenReturn(Optional.of(booking));
        when(bookingRepository.save(any(Booking.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(paymentRepository.save(any(PaymentTransaction.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        BookingService service = new BookingService(bookingRepository, fieldRepository, timeSlotRepository,
                maintenanceRepository, userRepository, paymentRepository, historyRepository, emailService,
                auditLogService, promotionService, fieldPricingService);
        service.processVnPayCallback(Map.of(
                "vnp_TxnRef", "TX-9",
                "vnp_ResponseCode", "00",
                "vnp_Amount", "10000000"));

        assertEquals(BookingStatus.CONFIRMED, booking.getStatus());
        verify(paymentRepository).closeOtherPendingPayments(
                15L, 9L, TransactionStatus.CANCELLED, "DUP_PAID");
    }

    @Test
    void counterBookingIsRejectedForTemporarilyBlockedSlot() {
        BookingRepository bookingRepository = mock(BookingRepository.class);
        FootballFieldRepository fieldRepository = mock(FootballFieldRepository.class);
        TimeSlotRepository timeSlotRepository = mock(TimeSlotRepository.class);
        FieldMaintenanceLogRepository maintenanceRepository = mock(FieldMaintenanceLogRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        PaymentTransactionRepository paymentRepository = mock(PaymentTransactionRepository.class);
        BookingStatusHistoryRepository historyRepository = mock(BookingStatusHistoryRepository.class);
        EmailOtpService emailService = mock(EmailOtpService.class);
        AuditLogService auditLogService = mock(AuditLogService.class);
        PromotionService promotionService = mock(PromotionService.class);
        FieldPricingService fieldPricingService = mock(FieldPricingService.class);

        User owner = User.builder().id(1L).username("owner").build();
        FootballField field = FootballField.builder().id(3L).name("Field")
                .status(FieldStatus.ACTIVE).build();
        TimeSlot slot = TimeSlot.builder().id(2L).slotName("Slot")
                .startTime(LocalTime.of(6, 0)).endTime(LocalTime.of(7, 30))
                .active(true).build();
        when(userRepository.findByUsername("owner")).thenReturn(Optional.of(owner));
        when(fieldRepository.findByIdWithLock(3L)).thenReturn(Optional.of(field));
        when(timeSlotRepository.findById(2L)).thenReturn(Optional.of(slot));
        when(bookingRepository.findLockedTimeSlotIds(eq(3L), any(LocalDate.class), any())).thenReturn(List.of());
        when(maintenanceRepository.findByFieldIdAndDate(eq(3L), any(LocalDate.class))).thenReturn(List.of(
                FieldMaintenanceLog.builder().timeSlot(slot).build()));

        BookingService service = new BookingService(bookingRepository, fieldRepository, timeSlotRepository,
                maintenanceRepository, userRepository, paymentRepository, historyRepository, emailService, auditLogService,
                promotionService, fieldPricingService);
        CounterBookingForm form = CounterBookingForm.builder()
                .fieldId(3L)
                .bookingDate(LocalDate.now(PromotionService.VN_ZONE).plusDays(1))
                .timeSlotId(2L)
                .customerName("Customer")
                .customerPhone("0900000000")
                .paymentChannel(PaymentChannel.CASH_AT_COUNTER)
                .paymentConfirmed(true)
                .build();

        assertThrows(SlotAlreadyBookedException.class, () -> service.createCounterBookingByOwner(form, "owner"));
        verify(bookingRepository, never()).save(any(Booking.class));
    }

    @Test
    void onlineBookingPersistsFinalReservedPriceSnapshotAndVnpayAmount() {
        BookingRepository bookingRepository = mock(BookingRepository.class);
        FootballFieldRepository fieldRepository = mock(FootballFieldRepository.class);
        TimeSlotRepository timeSlotRepository = mock(TimeSlotRepository.class);
        FieldMaintenanceLogRepository maintenanceRepository = mock(FieldMaintenanceLogRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        PaymentTransactionRepository paymentRepository = mock(PaymentTransactionRepository.class);
        BookingStatusHistoryRepository historyRepository = mock(BookingStatusHistoryRepository.class);
        EmailOtpService emailService = mock(EmailOtpService.class);
        AuditLogService auditLogService = mock(AuditLogService.class);
        PromotionService promotionService = mock(PromotionService.class);
        FieldPricingService fieldPricingService = mock(FieldPricingService.class);

        User user = User.builder().id(5L).username("customer").fullName("Test")
                .phone("0900000000").email("test@example.com").enabled(true).build();
        FootballField field = FootballField.builder().id(3L).name("Field")
                .status(FieldStatus.ACTIVE).basePricePerSlot(new BigDecimal("100000")).build();
        TimeSlot slot = TimeSlot.builder().id(2L).slotName("Slot")
                .startTime(LocalTime.of(6, 0)).endTime(LocalTime.of(7, 30))
                .peakHourExtraFee(new BigDecimal("10000")).active(true).build();
        when(userRepository.findByUsername("customer")).thenReturn(Optional.of(user));
        when(bookingRepository.countActivePendingBookingsByUser(eq(5L), any())).thenReturn(0L);
        when(fieldRepository.findByIdWithLock(3L)).thenReturn(Optional.of(field));
        when(timeSlotRepository.findById(2L)).thenReturn(Optional.of(slot));
        when(bookingRepository.findLockedTimeSlotIds(eq(3L), any(LocalDate.class), any())).thenReturn(List.of());
        when(maintenanceRepository.findByFieldIdAndDate(eq(3L), any(LocalDate.class))).thenReturn(List.of());
        when(bookingRepository.findActiveBookingsWithLock(eq(3L), eq(2L), any())).thenReturn(List.of());
        when(fieldPricingService.getPriceForDate(eq(field), any())).thenReturn(new BigDecimal("100000"));
        when(bookingRepository.findByBookingCode(anyString())).thenReturn(Optional.empty());

        PromotionPreviewResult preview = new PromotionPreviewResult(true, "ok", "PROMO",
                new BigDecimal("110000"), new BigDecimal("10000"),
                new BigDecimal("100000"), 2);
        PromotionPreviewResult reserved = new PromotionPreviewResult(true, "ok", "PROMO",
                new BigDecimal("110000"), new BigDecimal("25000"),
                new BigDecimal("85000"), 3);
        when(promotionService.previewPromotion(eq(3L), any(), any(), any(), eq("PROMO"), eq(user)))
                .thenReturn(preview);
        when(promotionService.reserveForBooking(eq(3L), any(), any(), any(), eq("PROMO"), eq(user), any()))
                .thenReturn(reserved);
        when(bookingRepository.save(any(Booking.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(paymentRepository.save(any(PaymentTransaction.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BookingService service = new BookingService(bookingRepository, fieldRepository, timeSlotRepository,
                maintenanceRepository, userRepository, paymentRepository, historyRepository, emailService, auditLogService,
                promotionService, fieldPricingService);
        CustomerBookingForm form = CustomerBookingForm.builder().fieldId(3L)
                .bookingDate(LocalDate.now(PromotionService.VN_ZONE).plusDays(1))
                .timeSlotId(2L).promoCode("PROMO").build();

        PaymentTransaction transaction = service.createOnlineCustomerBooking(form, "customer");

        assertEquals(new BigDecimal("110000"), transaction.getBooking().getOriginalAmount());
        assertEquals(new BigDecimal("25000"), transaction.getBooking().getDiscountAmount());
        assertEquals(new BigDecimal("85000"), transaction.getBooking().getTotalPrice());
        assertEquals("PROMO", transaction.getBooking().getPromotionCode());
        assertEquals(3, transaction.getBooking().getPromotionVersion());
        assertEquals(new BigDecimal("85000"), transaction.getAmount());
    }

    @Test
    void cleanupOfExpiredHoldReleasesReservedPromotion() {
        BookingRepository bookingRepository = mock(BookingRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        AuditLogService auditLogService = mock(AuditLogService.class);
        PromotionService promotionService = mock(PromotionService.class);
        BookingStatusHistoryRepository historyRepository = mock(BookingStatusHistoryRepository.class);
        Booking booking = Booking.builder().id(12L).bookingCode("B-12")
                .status(BookingStatus.PENDING_PAYMENT)
                .holdExpiresAt(LocalDateTime.now(PromotionService.VN_ZONE).minusMinutes(1))
                .field(FootballField.builder().name("Field").build())
                .timeSlot(TimeSlot.builder().slotName("Slot").build())
                .build();
        when(bookingRepository.findExpiredPendingBookingsWithLock(any())).thenReturn(List.of(booking));
        when(bookingRepository.save(booking)).thenReturn(booking);

        BookingCleanupScheduler scheduler = new BookingCleanupScheduler(bookingRepository, userRepository,
                auditLogService, promotionService, historyRepository);
        scheduler.cleanupExpiredPendingBookings();

        assertEquals(BookingStatus.EXPIRED_UNPAID, booking.getStatus());
        verify(promotionService).releaseReservation(12L);
    }
}
