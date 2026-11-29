package com.example.football.service;

import com.example.football.dto.RevenueReport;
import com.example.football.entity.Booking;
import com.example.football.entity.FinancialAllocationHistory;
import com.example.football.entity.FinancialRecord;
import com.example.football.entity.FootballField;
import com.example.football.entity.PaymentTransaction;
import com.example.football.entity.TimeSlot;
import com.example.football.entity.User;
import com.example.football.enums.*;
import com.example.football.repository.BookingRepository;
import com.example.football.repository.BookingStatusHistoryRepository;
import com.example.football.repository.FinancialAllocationHistoryRepository;
import com.example.football.repository.FinancialRecordRepository;
import com.example.football.repository.FootballFieldRepository;
import com.example.football.repository.PaymentTransactionRepository;
import com.example.football.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FinancialReportServiceTest {
    private final PaymentTransactionRepository paymentRepository = mock(PaymentTransactionRepository.class);
    private final BookingRepository bookingRepository = mock(BookingRepository.class);
    private final BookingStatusHistoryRepository historyRepository = mock(BookingStatusHistoryRepository.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final FinancialRecordRepository financialRecordRepository = mock(FinancialRecordRepository.class);
    private final FinancialAllocationHistoryRepository allocationRepository =
            mock(FinancialAllocationHistoryRepository.class);
    private final FootballFieldRepository fieldRepository = mock(FootballFieldRepository.class);
    private final FinancialReportService service = new FinancialReportService(paymentRepository, bookingRepository,
            historyRepository, userRepository, financialRecordRepository, allocationRepository, fieldRepository);

    private User owner;
    private FootballField field;
    private Booking completedBooking;

    @BeforeEach
    void setUp() {
        owner = User.builder().id(1L).username("owner").fullName("Owner Demo").build();
        field = FootballField.builder().id(4L).createdBy(owner).name("Sân A").fieldCode("SAN-A").build();
        completedBooking = Booking.builder().id(12L).bookingCode("BK-12").field(field)
                .bookingDate(LocalDate.of(2026, 3, 10))
                .timeSlot(TimeSlot.builder().startTime(LocalTime.of(10, 0)).endTime(LocalTime.of(11, 30)).build())
                .slotStartTime(LocalTime.of(10, 0)).slotEndTime(LocalTime.of(11, 30))
                .status(BookingStatus.COMPLETED).paymentStatus(PaymentStatus.PAID).build();
        when(fieldRepository.findByCreatedBy_UsernameOrderByIdDesc("owner")).thenReturn(List.of(field));
        when(userRepository.findByUsername("owner")).thenReturn(Optional.of(owner));
        when(financialRecordRepository.findVerifiedDecreasesAsOf(eq("owner"), any())).thenReturn(List.of());
        when(financialRecordRepository.sumPendingRefunds(eq("owner"), any(), any())).thenReturn(BigDecimal.ZERO);
        when(paymentRepository.sumPendingRefundsForOwner(eq("owner"), any(), any())).thenReturn(BigDecimal.ZERO);
        when(bookingRepository.findCompletedBookingsForOwner(eq("owner"), any(), any(), any()))
                .thenReturn(List.of(completedBooking), List.of());
    }

    @Test
    void reportUsesRecognitionPeriodAndBalancesAllocatedAndUnallocatedCollections() {
        FinancialRecord receipt = FinancialRecord.builder().id(31L).recordCode("FR-31").owner(owner)
                .recordType(FinancialRecordType.COLLECTION).status(FinancialRecordStatus.VERIFIED)
                .amount(new BigDecimal("50")).paymentChannel(PaymentChannel.CASH_AT_COUNTER)
                .verifiedAt(LocalDateTime.of(2026, 3, 19, 12, 0)).build();
        FinancialRecord adjustment = FinancialRecord.builder().id(32L).recordCode("FR-32").owner(owner)
                .recordType(FinancialRecordType.DECREASE_ADJUSTMENT).status(FinancialRecordStatus.VERIFIED)
                .amount(new BigDecimal("10")).booking(completedBooking).field(field)
                .verifiedAt(LocalDateTime.of(2026, 3, 20, 12, 0)).build();
        PaymentTransaction onlinePayment = payment(completedBooking, PaymentChannel.VNPAY, "100",
                PaymentTransactionType.PAYMENT, LocalDateTime.of(2026, 3, 18, 12, 0));
        FinancialAllocationHistory linkedPart = FinancialAllocationHistory.builder().financialRecord(receipt)
                .booking(completedBooking).allocatedAmount(new BigDecimal("30"))
                .validFrom(LocalDateTime.of(2026, 3, 19, 12, 0)).build();
        FinancialAllocationHistory unallocatedPart = FinancialAllocationHistory.builder().financialRecord(receipt)
                .allocatedAmount(new BigDecimal("20")).validFrom(LocalDateTime.of(2026, 3, 19, 12, 0)).build();

        when(paymentRepository.findVerifiedTransactionsForReport(eq("owner"), isNull(), any(), any(), any()))
                .thenReturn(List.of(onlinePayment), List.of());
        when(financialRecordRepository.findVerifiedRecordsForReport(eq("owner"), isNull(), any(), any(), any()))
                .thenReturn(List.of(receipt, adjustment), List.of());
        when(financialRecordRepository.findVerifiedDecreasesAsOf(eq("owner"), any())).thenReturn(List.of(adjustment));
        when(allocationRepository.findValidForRecordsAsOf(anyList(), any()))
                .thenReturn(List.of(linkedPart, unallocatedPart));

        RevenueReport report = service.getRevenueReport(ReportPeriod.MONTH,
                LocalDate.of(2026, 3, 19), null, "owner");

        assertEquals(new BigDecimal("100"), report.getOnlineRevenue());
        assertEquals(new BigDecimal("50"), report.getOnsiteRevenue());
        assertEquals(new BigDecimal("10"), report.getDecreaseAdjustments());
        assertEquals(BigDecimal.ZERO, report.getExternalRefunds());
        assertEquals(new BigDecimal("140"), report.getNetRevenue());
        assertEquals(new BigDecimal("120"), report.getValidOrderNetRevenue());
        assertEquals(new BigDecimal("20"), report.getUnallocatedNetRevenue());
        assertEquals(report.getNetRevenue(),
                report.getValidOrderNetRevenue().add(report.getUnallocatedNetRevenue()));
        assertEquals(new BigDecimal("1.5"), report.getCompletedHours());
        assertEquals(1, report.getCompletedOrders());
        assertEquals(new BigDecimal("120"), report.getFieldRows().get(0).getAllocatedNetRevenue());
        assertNull(report.getChangePercent());
        assertEquals("—", report.getChangePercentDisplay());

        verify(paymentRepository).findVerifiedTransactionsForReport(eq("owner"), isNull(),
                eq(LocalDateTime.of(2026, 3, 1, 0, 0)),
                eq(LocalDateTime.of(2026, 4, 1, 0, 0)), any());
    }

    @Test
    void weekUsesMondayToMondayRangeAndPreviousPeriodComparison() {
        PaymentTransaction currentPayment = payment(completedBooking, PaymentChannel.VNPAY, "200",
                PaymentTransactionType.PAYMENT, LocalDateTime.of(2026, 3, 18, 12, 0));
        PaymentTransaction previousPayment = payment(completedBooking, PaymentChannel.VNPAY, "100",
                PaymentTransactionType.PAYMENT, LocalDateTime.of(2026, 3, 9, 12, 0));
        when(paymentRepository.findVerifiedTransactionsForReport(eq("owner"), isNull(), any(), any(), any()))
                .thenReturn(List.of(currentPayment), List.of(previousPayment));
        when(financialRecordRepository.findVerifiedRecordsForReport(eq("owner"), isNull(), any(), any(), any()))
                .thenReturn(List.of(), List.of());
        when(bookingRepository.findCompletedBookingsForOwner(eq("owner"), any(), any(), any()))
                .thenReturn(List.of(), List.of());

        RevenueReport report = service.getRevenueReport(ReportPeriod.WEEK,
                LocalDate.of(2026, 3, 18), null, "owner");

        assertEquals(LocalDate.of(2026, 3, 16), report.getFrom());
        assertEquals(LocalDate.of(2026, 3, 22), report.getTo());
        assertEquals(new BigDecimal("100"), report.getChangeAmount());
        assertEquals(new BigDecimal("100.0"), report.getChangePercent());

        ArgumentCaptor<LocalDateTime> fromCaptor = ArgumentCaptor.forClass(LocalDateTime.class);
        ArgumentCaptor<LocalDateTime> toCaptor = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(paymentRepository, times(2)).findVerifiedTransactionsForReport(eq("owner"), isNull(),
                fromCaptor.capture(), toCaptor.capture(), any());
        assertEquals(List.of(LocalDateTime.of(2026, 3, 16, 0, 0), LocalDateTime.of(2026, 3, 9, 0, 0)),
                fromCaptor.getAllValues());
        assertEquals(List.of(LocalDateTime.of(2026, 3, 23, 0, 0), LocalDateTime.of(2026, 3, 16, 0, 0)),
                toCaptor.getAllValues());
    }

    @Test
    void linkedRefundAndAdjustmentForSameReceiptAreDeductedOnlyOnce() {
        PaymentTransaction original = payment(completedBooking, PaymentChannel.VNPAY, "100",
                PaymentTransactionType.PAYMENT, LocalDateTime.of(2026, 3, 18, 12, 0));
        original.setId(100L);
        PaymentTransaction refund = payment(completedBooking, PaymentChannel.VNPAY, "20",
                PaymentTransactionType.REFUND, LocalDateTime.of(2026, 3, 19, 12, 0));
        refund.setOriginalTransaction(original);
        FinancialRecord adjustment = FinancialRecord.builder().id(41L).recordCode("ADJ-41").owner(owner)
                .recordType(FinancialRecordType.DECREASE_ADJUSTMENT).status(FinancialRecordStatus.VERIFIED)
                .amount(new BigDecimal("20")).booking(completedBooking).field(field)
                .originalPaymentTransaction(original).verifiedAt(LocalDateTime.of(2026, 3, 19, 12, 0)).build();
        FinancialRecord duplicateExternalRefund = FinancialRecord.builder().id(42L).recordCode("REF-42")
                .owner(owner).recordType(FinancialRecordType.EXTERNAL_REFUND).status(FinancialRecordStatus.VERIFIED)
                .amount(new BigDecimal("20")).booking(completedBooking).field(field)
                .originalFinancialRecord(adjustment).verifiedAt(LocalDateTime.of(2026, 3, 19, 12, 0)).build();
        when(paymentRepository.findVerifiedTransactionsForReport(eq("owner"), isNull(), any(), any(), any()))
                .thenReturn(List.of(original, refund), List.of());
        when(paymentRepository.findSuccessfulRefundsAsOf(eq("owner"), isNull(), any())).thenReturn(List.of(refund));
        when(financialRecordRepository.findVerifiedRecordsForReport(eq("owner"), isNull(), any(), any(), any()))
                .thenReturn(List.of(adjustment, duplicateExternalRefund), List.of());
        when(financialRecordRepository.findVerifiedDecreasesAsOf(eq("owner"), any())).thenReturn(List.of(adjustment));
        when(bookingRepository.findCompletedBookingsForOwner(eq("owner"), any(), any(), any()))
                .thenReturn(List.of(), List.of());

        RevenueReport report = service.getRevenueReport(ReportPeriod.MONTH,
                LocalDate.of(2026, 3, 19), null, "owner");

        assertEquals(new BigDecimal("100"), report.getOnlineRevenue());
        assertEquals(new BigDecimal("20"), report.getDecreaseAdjustments());
        assertEquals(BigDecimal.ZERO, report.getExternalRefunds());
        assertEquals(new BigDecimal("80"), report.getNetRevenue());
        assertEquals(2, report.getTransactions().size());
    }

    @Test
    void reportRejectsAFieldThatDoesNotBelongToTheAuthenticatedOwner() {
        assertThrows(IllegalArgumentException.class, () -> service.getRevenueReport(ReportPeriod.MONTH,
                LocalDate.of(2026, 3, 19), 99L, "owner"));
        verifyNoInteractions(paymentRepository);
    }

    @Test
    void confirmingRefundRecordsCompletionTimeAndTerminalBookingState() {
        Booking refundBooking = Booking.builder().id(12L)
                .status(BookingStatus.CANCELLED_REFUND_PENDING)
                .paymentStatus(PaymentStatus.REFUND_PENDING)
                .paidAmount(new BigDecimal("85000"))
                .build();
        PaymentTransaction refund = PaymentTransaction.builder().id(7L).booking(refundBooking)
                .transactionType(PaymentTransactionType.REFUND)
                .status(TransactionStatus.PENDING)
                .amount(new BigDecimal("85000"))
                .build();
        when(paymentRepository.findByIdWithBookingAndOwnerAndLock(7L, "owner")).thenReturn(Optional.of(refund));
        when(bookingRepository.findByIdWithDetailsAndLock(12L)).thenReturn(Optional.of(refundBooking));

        service.confirmRefund(7L, new BigDecimal("85000"), "owner");

        assertEquals(TransactionStatus.SUCCESS, refund.getStatus());
        assertEquals(PaymentStatus.REFUNDED, refundBooking.getPaymentStatus());
        assertEquals(BookingStatus.CANCELLED_REFUNDED, refundBooking.getStatus());
        assertEquals(BigDecimal.ZERO, refundBooking.getPaidAmount());
        assertEquals("owner", refund.getRecordedBy().getUsername());
        assertNotNull(refund.getPaidAt());
        verify(historyRepository).save(any());
    }

    private PaymentTransaction payment(Booking booking, PaymentChannel channel, String amount,
                                       PaymentTransactionType type, LocalDateTime paidAt) {
        return PaymentTransaction.builder().booking(booking).paymentChannel(channel)
                .transactionType(type).status(TransactionStatus.SUCCESS).amount(new BigDecimal(amount))
                .paidAt(paidAt).txnRef("TX-" + amount + "-" + type).build();
    }
}
