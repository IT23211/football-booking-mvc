package com.example.football.service;

import com.example.football.dto.FinancialTransactionRow;
import com.example.football.dto.RefundQueueItem;
import com.example.football.dto.RevenueChartPoint;
import com.example.football.dto.RevenueFieldRow;
import com.example.football.dto.RevenueReport;
import com.example.football.entity.Booking;
import com.example.football.entity.BookingStatusHistory;
import com.example.football.entity.FinancialAllocationHistory;
import com.example.football.entity.FinancialRecord;
import com.example.football.entity.FootballField;
import com.example.football.entity.PaymentTransaction;
import com.example.football.enums.*;
import com.example.football.repository.BookingRepository;
import com.example.football.repository.BookingStatusHistoryRepository;
import com.example.football.repository.FinancialAllocationHistoryRepository;
import com.example.football.repository.FinancialRecordRepository;
import com.example.football.repository.FootballFieldRepository;
import com.example.football.repository.PaymentTransactionRepository;
import com.example.football.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class FinancialReportService {
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter DAY_LABEL = DateTimeFormatter.ofPattern("dd/MM");
    private static final DateTimeFormatter MONTH_LABEL = DateTimeFormatter.ofPattern("MM/yyyy");
    private static final BigDecimal ZERO = BigDecimal.ZERO;

    private final PaymentTransactionRepository paymentTransactionRepository;
    private final BookingRepository bookingRepository;
    private final BookingStatusHistoryRepository bookingStatusHistoryRepository;
    private final UserRepository userRepository;
    private final FinancialRecordRepository financialRecordRepository;
    private final FinancialAllocationHistoryRepository allocationHistoryRepository;
    private final FootballFieldRepository footballFieldRepository;

    @Value("${payments.refund-sla-days:3}")
    private int refundSlaDays;

    public int getRefundSlaDays() {
        return refundSlaDays;
    }

    @Transactional(readOnly = true)
    public List<PaymentTransaction> getOwnerPaymentHistory(String ownerUsername) {
        return paymentTransactionRepository.findAllWithBookingDetailsForOwner(ownerUsername);
    }

    @Transactional(readOnly = true)
    public List<PaymentTransaction> getCustomerPaymentHistory(String username) {
        return paymentTransactionRepository.findAllForCustomer(username);
    }

    @Transactional(readOnly = true)
    public List<RefundQueueItem> getPendingRefunds(String ownerUsername) {
        LocalDateTime now = LocalDateTime.now(VN_ZONE);
        return paymentTransactionRepository.findPendingRefundsForOwner(ownerUsername).stream()
                .map(tx -> {
                    LocalDateTime dueAt = tx.getCreatedAt().plusDays(refundSlaDays);
                    return new RefundQueueItem(tx, dueAt, now.isAfter(dueAt));
                })
                .toList();
    }

    @Transactional
    public void confirmRefund(Long transactionId, BigDecimal refundedAmount, String ownerUsername) {
        PaymentTransaction transaction = paymentTransactionRepository
                .findByIdWithBookingAndOwnerAndLock(transactionId, ownerUsername)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy khoản hoàn tiền."));
        if (transaction.getTransactionType() != PaymentTransactionType.REFUND
                || transaction.getStatus() != TransactionStatus.PENDING) {
            throw new IllegalStateException("Khoản hoàn này không còn ở trạng thái chờ xử lý.");
        }
        if (refundedAmount == null || refundedAmount.signum() <= 0
                || refundedAmount.compareTo(transaction.getAmount()) != 0) {
            throw new IllegalArgumentException("Số tiền hoàn phải đúng bằng số tiền cần hoàn: "
                    + transaction.getAmount() + " VNĐ.");
        }
        Booking booking = bookingRepository.findByIdWithDetailsAndLock(transaction.getBooking().getId())
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn đặt sân."));
        if (booking.getPaymentStatus() != PaymentStatus.REFUND_PENDING
                || booking.getStatus() != BookingStatus.CANCELLED_REFUND_PENDING) {
            throw new IllegalStateException("Trạng thái đơn không còn khớp với khoản hoàn đang chờ.");
        }
        var owner = userRepository.findByUsername(ownerUsername)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy tài khoản Chủ sân."));

        LocalDateTime refundedAt = LocalDateTime.now(VN_ZONE);
        transaction.setStatus(TransactionStatus.SUCCESS);
        transaction.setPaidAt(refundedAt);
        transaction.setRecordedBy(owner);
        transaction.setResponseCode("OWNER_OK");
        paymentTransactionRepository.save(transaction);

        BookingStatus oldStatus = booking.getStatus();
        booking.setPaymentStatus(PaymentStatus.REFUNDED);
        booking.setStatus(BookingStatus.CANCELLED_REFUNDED);
        booking.setPaidAmount(BigDecimal.ZERO);
        bookingRepository.save(booking);
        bookingStatusHistoryRepository.save(BookingStatusHistory.builder()
                .booking(booking)
                .previousStatus(oldStatus)
                .newStatus(BookingStatus.CANCELLED_REFUNDED)
                .actorName(ownerUsername)
                .reason("Chủ sân xác nhận đã hoàn " + transaction.getAmount() + " VNĐ.")
                .build());
    }

    @Transactional(readOnly = true)
    public RevenueReport getRevenueReport(ReportPeriod period, LocalDate selectedDate, Long fieldId,
                                          String ownerUsername) {
        LocalDate anchor = selectedDate == null ? LocalDate.now(VN_ZONE) : selectedDate;
        LocalDateTime asOf = LocalDateTime.now(VN_ZONE);
        PeriodRange current = range(period, anchor);
        PeriodRange previous = previousRange(period, current);
        List<FootballField> fields = footballFieldRepository.findByCreatedBy_UsernameOrderByIdDesc(ownerUsername);
        if (fieldId != null && fields.stream().noneMatch(field -> field.getId().equals(fieldId))) {
            throw new IllegalArgumentException("Không tìm thấy sân thuộc cơ sở của Chủ sân.");
        }
        String ownerDisplayName = userRepository.findByUsername(ownerUsername)
                .map(user -> user.getFacilityName() == null || user.getFacilityName().isBlank()
                        ? "Cơ sở " + user.getFullName() : user.getFacilityName().trim())
                .orElse(ownerUsername);

        String facilityName = ownerDisplayName;
        PeriodData currentData = calculatePeriod(period, current, asOf, fieldId, ownerUsername, fields, facilityName);
        PeriodData previousData = calculatePeriod(period, previous, asOf, fieldId, ownerUsername, fields, facilityName);
        BigDecimal change = currentData.validOrderNet.subtract(previousData.validOrderNet);
        BigDecimal changePercent = previousData.validOrderNet.signum() <= 0
                ? null
                : change.multiply(BigDecimal.valueOf(100))
                .divide(previousData.validOrderNet, 1, RoundingMode.HALF_UP);

        BigDecimal pendingFinancialRefunds = zeroIfNull(financialRecordRepository
                .sumPendingRefunds(ownerUsername, fieldId, asOf));
        BigDecimal pendingTransactionRefunds = zeroIfNull(paymentTransactionRepository
                .sumPendingRefundsForOwner(ownerUsername, fieldId, asOf));
        return new RevenueReport(period, current.from, current.toExclusive.minusDays(1), current.toExclusive.atStartOfDay(),
                asOf, facilityName, fieldId,
                fieldId == null ? "Tất cả sân" : fields.stream()
                        .filter(field -> field.getId().equals(fieldId)).findFirst().orElseThrow().getName(),
                currentData.online, currentData.onsite, currentData.adjustments, currentData.refunds,
                currentData.net, currentData.validOrderNet, currentData.unallocatedNet,
                pendingFinancialRefunds.add(pendingTransactionRefunds), previousData.validOrderNet, change,
                changePercent, currentData.completedOrders, hours(currentData.completedMinutes),
                currentData.chartPoints, currentData.fieldRows, currentData.transactions);
    }

    private PeriodData calculatePeriod(ReportPeriod period, PeriodRange range, LocalDateTime asOf, Long fieldId,
                                       String ownerUsername, List<FootballField> ownerFields,
                                       String facilityName) {
        List<PaymentTransaction> paymentTransactions = paymentTransactionRepository.findVerifiedTransactionsForReport(
                ownerUsername, fieldId, range.from.atStartOfDay(), range.toExclusive.atStartOfDay(), asOf);
        List<FinancialRecord> financialRecords = financialRecordRepository.findVerifiedRecordsForReport(
                ownerUsername, fieldId, range.from.atStartOfDay(), range.toExclusive.atStartOfDay(), asOf);
        List<FinancialRecord> adjustmentsAsOf = financialRecordRepository.findVerifiedDecreasesAsOf(ownerUsername, asOf);
        Map<String, Integer> adjustmentKeys = new HashMap<>();
        for (FinancialRecord adjustment : adjustmentsAsOf) {
            if (adjustment.getOriginalPaymentTransaction() != null) {
                addKey(adjustmentKeys, originalAmountKey(adjustment.getOriginalPaymentTransaction().getId(),
                        adjustment.getAmount()));
            }
        }
        Map<String, Integer> refundTransactionKeys = new HashMap<>();
        for (PaymentTransaction transaction : paymentTransactionRepository.findSuccessfulRefundsAsOf(
                ownerUsername, fieldId, asOf)) {
            if (transaction.getOriginalTransaction() != null) {
                addKey(refundTransactionKeys, originalAmountKey(transaction.getOriginalTransaction().getId(),
                        transaction.getAmount()));
            }
        }

        List<FinancialEvent> events = new ArrayList<>();
        for (PaymentTransaction transaction : paymentTransactions) {
            BigDecimal signedAmount = transaction.getTransactionType() == PaymentTransactionType.REFUND
                    ? transaction.getAmount().negate() : transaction.getAmount();
            if (transaction.getTransactionType() == PaymentTransactionType.REFUND
                    && transaction.getOriginalTransaction() != null
                    && consumeKey(adjustmentKeys, originalAmountKey(transaction.getOriginalTransaction().getId(),
                    transaction.getAmount()))) {
                continue;
            }
            events.add(FinancialEvent.from(transaction, signedAmount));
        }
        for (FinancialRecord record : financialRecords) {
            if (record.getRecordType() == FinancialRecordType.EXTERNAL_REFUND
                    && record.getOriginalPaymentTransaction() != null
                    && consumeKey(refundTransactionKeys, originalAmountKey(
                    record.getOriginalPaymentTransaction().getId(), record.getAmount()))) {
                continue;
            }
            if (record.getRecordType() == FinancialRecordType.EXTERNAL_REFUND
                    && record.getOriginalPaymentTransaction() != null
                    && consumeKey(adjustmentKeys, originalAmountKey(
                    record.getOriginalPaymentTransaction().getId(), record.getAmount()))) {
                continue;
            }
            if (record.getRecordType() == FinancialRecordType.EXTERNAL_REFUND
                    && record.getOriginalFinancialRecord() != null
                    && record.getOriginalFinancialRecord().getRecordType() == FinancialRecordType.DECREASE_ADJUSTMENT
                    && record.getOriginalFinancialRecord().getStatus() == FinancialRecordStatus.VERIFIED
                    && record.getOriginalFinancialRecord().getVerifiedAt() != null
                    && !record.getOriginalFinancialRecord().getVerifiedAt().isAfter(asOf)) {
                continue;
            }
            BigDecimal signedAmount = record.getRecordType() == FinancialRecordType.COLLECTION
                    ? record.getAmount() : record.getAmount().negate();
            events.add(FinancialEvent.from(record, signedAmount));
        }
        events.sort(Comparator.comparing(FinancialEvent::recordedAt).thenComparing(FinancialEvent::sortCode));

        Map<Long, List<FinancialAllocationHistory>> historiesByRecord = loadAllocations(financialRecords, asOf);
        Set<Long> ownerFieldIds = new HashSet<>();
        Map<Long, MutableFieldTotals> fieldTotals = new LinkedHashMap<>();
        for (FootballField field : ownerFields) {
            if (fieldId == null || field.getId().equals(fieldId)) {
                ownerFieldIds.add(field.getId());
                fieldTotals.put(field.getId(), new MutableFieldTotals(field.getName(), field.getFieldCode()));
            }
        }

        PeriodData data = new PeriodData();
        for (FinancialEvent event : events) {
            List<FinancialAllocationHistory> recordHistories = event.financialRecordId == null
                    ? null : historiesByRecord.get(event.financialRecordId);
            Allocation allocation = allocate(event, recordHistories,
                    ownerUsername, ownerFieldIds);
            data.unallocatedNet = data.unallocatedNet.add(allocation.unallocated);
            data.validOrderNet = data.validOrderNet.add(allocation.allocated);
            allocation.byField.forEach((id, amount) -> {
                MutableFieldTotals total = fieldTotals.get(id);
                if (total != null) total.allocatedNet = total.allocatedNet.add(amount);
                else {
                    data.validOrderNet = data.validOrderNet.subtract(amount);
                    data.unallocatedNet = data.unallocatedNet.add(amount);
                }
            });
            if (event.kind == EventKind.ONLINE_COLLECTION) {
                data.online = data.online.add(event.amount);
            } else if (event.kind == EventKind.ONSITE_COLLECTION) {
                data.onsite = data.onsite.add(event.amount);
            } else if (event.kind == EventKind.ADJUSTMENT) {
                data.adjustments = data.adjustments.add(event.amount.negate());
            } else if (event.kind == EventKind.REFUND) {
                data.refunds = data.refunds.add(event.amount.negate());
            }
            data.transactions.add(event.toRow(allocation.fullyAllocated(), facilityName));
            data.chartBuckets.merge(chartBucket(period, event.recordedAt),
                    allocation.allocated, BigDecimal::add);
        }

        List<Booking> completed = bookingRepository.findCompletedBookingsForOwner(ownerUsername, fieldId,
                range.from.minusDays(1), range.toExclusive);
        for (Booking booking : completed) {
            LocalDateTime endAt = LocalDateTime.of(booking.getBookingDate(), booking.getEffectiveSlotEndTime());
            if (endAt.isBefore(range.from.atStartOfDay()) || !endAt.isBefore(range.toExclusive.atStartOfDay())) {
                continue;
            }
            long minutes = Duration.between(booking.getEffectiveSlotStartTime(),
                    booking.getEffectiveSlotEndTime()).toMinutes();
            if (minutes <= 0) continue;
            data.completedOrders++;
            data.completedMinutes += minutes;
            MutableFieldTotals totals = fieldTotals.get(booking.getField().getId());
            if (totals != null) {
                totals.completedOrders++;
                totals.completedMinutes += minutes;
            }
        }
        data.fieldRows = fieldTotals.values().stream()
                .map(total -> new RevenueFieldRow(total.name, total.code, total.completedOrders,
                        hours(total.completedMinutes), total.allocatedNet))
                .sorted(Comparator.comparing(RevenueFieldRow::getAllocatedNetRevenue).reversed())
                .toList();
        data.transactions.sort(Comparator.comparing(FinancialTransactionRow::getRecordedAt)
                .thenComparing(FinancialTransactionRow::getRecordCode));
        data.chartPoints = makeChartPoints(period, range, data.chartBuckets);
        data.net = data.online.add(data.onsite).subtract(data.adjustments).subtract(data.refunds);
        return data;
    }

    private Map<Long, List<FinancialAllocationHistory>> loadAllocations(List<FinancialRecord> records,
                                                                       LocalDateTime asOf) {
        List<Long> recordIds = records.stream().map(FinancialRecord::getId).toList();
        if (recordIds.isEmpty()) return Map.of();
        Map<Long, List<FinancialAllocationHistory>> result = new HashMap<>();
        for (FinancialAllocationHistory history : allocationHistoryRepository
                .findValidForRecordsAsOf(recordIds, asOf)) {
            result.computeIfAbsent(history.getFinancialRecord().getId(), ignored -> new ArrayList<>()).add(history);
        }
        return result;
    }

    private Allocation allocate(FinancialEvent event, List<FinancialAllocationHistory> histories,
                                String ownerUsername, Set<Long> ownerFieldIds) {
        BigDecimal remaining = event.amount.abs();
        BigDecimal linked = ZERO;
        BigDecimal unallocated = ZERO;
        Map<Long, BigDecimal> byField = new HashMap<>();
        if (event.financialRecordId == null) {
            Booking booking = event.booking;
            if (remaining.signum() > 0 && isValidOrder(booking, ownerUsername, ownerFieldIds)) {
                linked = remaining;
                byField.put(booking.getField().getId(), signed(linked, event.amount));
            } else {
                unallocated = remaining;
            }
        } else if (histories != null && !histories.isEmpty()) {
            for (FinancialAllocationHistory history : histories) {
                if (remaining.signum() == 0) break;
                BigDecimal portion = history.getAllocatedAmount().abs().min(remaining);
                if (isValidOrder(history.getBooking(), ownerUsername, ownerFieldIds)) {
                    linked = linked.add(portion);
                    byField.merge(history.getBooking().getField().getId(), signed(portion, event.amount),
                            BigDecimal::add);
                } else {
                    unallocated = unallocated.add(portion);
                }
                remaining = remaining.subtract(portion);
            }
            unallocated = unallocated.add(remaining);
        } else if (event.booking != null) {
            if (isValidOrder(event.booking, ownerUsername, ownerFieldIds)) {
                linked = remaining;
                byField.put(event.booking.getField().getId(), signed(linked, event.amount));
            } else {
                unallocated = remaining;
            }
        } else {
            unallocated = remaining;
        }
        BigDecimal signedLinked = signed(linked, event.amount);
        BigDecimal signedUnallocated = signed(unallocated, event.amount);
        return new Allocation(signedLinked, signedUnallocated, byField,
                unallocated.signum() == 0 && linked.compareTo(event.amount.abs()) == 0);
    }

    private boolean isValidOrder(Booking booking, String ownerUsername, Set<Long> ownerFieldIds) {
        if (booking == null || booking.getField() == null || booking.getStatus() == null) return false;
        if (!ownerFieldIds.contains(booking.getField().getId())
                || booking.getField().getCreatedBy() == null
                || !ownerUsername.equals(booking.getField().getCreatedBy().getUsername())) return false;
        return booking.getStatus() == BookingStatus.CONFIRMED
                || booking.getStatus() == BookingStatus.ARRIVED
                || booking.getStatus() == BookingStatus.NO_SHOW_PENDING
                || booking.getStatus() == BookingStatus.COMPLETED
                || booking.getStatus() == BookingStatus.CANCELLED_NO_REFUND;
    }

    private List<RevenueChartPoint> makeChartPoints(ReportPeriod period, PeriodRange range,
                                                    Map<String, BigDecimal> buckets) {
        boolean byDay = period == ReportPeriod.WEEK || period == ReportPeriod.MONTH;
        List<LocalDate> labels = new ArrayList<>();
        if (byDay) {
            for (LocalDate day = range.from; day.isBefore(range.toExclusive); day = day.plusDays(1)) {
                labels.add(day);
            }
        } else {
            for (LocalDate month = range.from.withDayOfMonth(1); month.isBefore(range.toExclusive);
                 month = month.plusMonths(1)) {
                labels.add(month);
            }
        }
        BigDecimal max = labels.stream().map(date -> buckets.getOrDefault(
                byDay ? date.format(DAY_LABEL) : YearMonth.from(date).format(MONTH_LABEL), ZERO))
                .max(BigDecimal::compareTo).orElse(ZERO);
        return labels.stream().map(date -> {
            String label = byDay ? date.format(DAY_LABEL) : YearMonth.from(date).format(MONTH_LABEL);
            BigDecimal value = buckets.getOrDefault(label, ZERO);
            int bar = max.signum() <= 0 ? 0 : value.max(ZERO).multiply(BigDecimal.valueOf(100))
                    .divide(max, 0, RoundingMode.HALF_UP).intValue();
            return new RevenueChartPoint(label, value, bar);
        }).toList();
    }

    private String chartBucket(ReportPeriod period, LocalDateTime recordedAt) {
        return period == ReportPeriod.WEEK || period == ReportPeriod.MONTH
                ? recordedAt.toLocalDate().format(DAY_LABEL)
                : YearMonth.from(recordedAt).format(MONTH_LABEL);
    }

    private PeriodRange range(ReportPeriod period, LocalDate anchor) {
        return switch (period) {
            case WEEK -> {
                LocalDate from = anchor.minusDays(anchor.getDayOfWeek().getValue() - 1L);
                yield new PeriodRange(from, from.plusDays(7));
            }
            case MONTH -> {
                LocalDate from = anchor.withDayOfMonth(1);
                yield new PeriodRange(from, from.plusMonths(1));
            }
            case QUARTER -> {
                int firstMonth = ((anchor.getMonthValue() - 1) / 3) * 3 + 1;
                LocalDate from = LocalDate.of(anchor.getYear(), firstMonth, 1);
                yield new PeriodRange(from, from.plusMonths(3));
            }
            case YEAR -> {
                LocalDate from = LocalDate.of(anchor.getYear(), 1, 1);
                yield new PeriodRange(from, from.plusYears(1));
            }
        };
    }

    private PeriodRange previousRange(ReportPeriod period, PeriodRange current) {
        return switch (period) {
            case WEEK -> new PeriodRange(current.from.minusWeeks(1), current.from);
            case MONTH -> new PeriodRange(current.from.minusMonths(1), current.from);
            case QUARTER -> new PeriodRange(current.from.minusMonths(3), current.from);
            case YEAR -> new PeriodRange(current.from.minusYears(1), current.from);
        };
    }

    private String originalAmountKey(Long originalId, BigDecimal amount) {
        return originalId + ":" + amount.stripTrailingZeros().toPlainString();
    }

    private void addKey(Map<String, Integer> keys, String key) {
        keys.merge(key, 1, Integer::sum);
    }

    private boolean consumeKey(Map<String, Integer> keys, String key) {
        Integer count = keys.get(key);
        if (count == null) return false;
        if (count == 1) keys.remove(key);
        else keys.put(key, count - 1);
        return true;
    }

    private BigDecimal signed(BigDecimal amount, BigDecimal signSource) {
        return signSource.signum() < 0 ? amount.negate() : amount;
    }

    private BigDecimal hours(long minutes) {
        return BigDecimal.valueOf(minutes).divide(BigDecimal.valueOf(60), 1, RoundingMode.HALF_UP);
    }

    private BigDecimal zeroIfNull(BigDecimal value) {
        return value == null ? ZERO : value;
    }

    private record PeriodRange(LocalDate from, LocalDate toExclusive) {
    }

    private enum EventKind {
        ONLINE_COLLECTION, ONSITE_COLLECTION, ADJUSTMENT, REFUND
    }

    private record Allocation(BigDecimal allocated, BigDecimal unallocated, Map<Long, BigDecimal> byField,
                              boolean fullyAllocated) {
    }

    private static final class PeriodData {
        private BigDecimal online = ZERO;
        private BigDecimal onsite = ZERO;
        private BigDecimal adjustments = ZERO;
        private BigDecimal refunds = ZERO;
        private BigDecimal net = ZERO;
        private BigDecimal validOrderNet = ZERO;
        private BigDecimal unallocatedNet = ZERO;
        private long completedOrders;
        private long completedMinutes;
        private List<RevenueFieldRow> fieldRows = List.of();
        private List<RevenueChartPoint> chartPoints = List.of();
        private final List<FinancialTransactionRow> transactions = new ArrayList<>();
        private final Map<String, BigDecimal> chartBuckets = new LinkedHashMap<>();
    }

    private static final class MutableFieldTotals {
        private final String name;
        private final String code;
        private BigDecimal allocatedNet = ZERO;
        private long completedOrders;
        private long completedMinutes;

        private MutableFieldTotals(String name, String code) {
            this.name = name;
            this.code = code;
        }
    }

    private static final class FinancialEvent {
        private final LocalDateTime recordedAt;
        private final String sortCode;
        private final Long financialRecordId;
        private final Booking booking;
        private final EventKind kind;
        private final BigDecimal amount;
        private final PaymentChannel channel;
        private final String recordCode;
        private final String providerCode;
        private final String originalCode;
        private final String bookingCode;
        private final String fieldName;
        private final String transactionType;
        private final String paymentMethod;
        private final String recordedBy;

        private FinancialEvent(LocalDateTime recordedAt, String sortCode, Long financialRecordId, Booking booking,
                               EventKind kind, BigDecimal amount, PaymentChannel channel, String recordCode,
                               String providerCode, String originalCode, String bookingCode, String fieldName,
                               String transactionType, String paymentMethod, String recordedBy) {
            this.recordedAt = recordedAt;
            this.sortCode = sortCode;
            this.financialRecordId = financialRecordId;
            this.booking = booking;
            this.kind = kind;
            this.amount = amount;
            this.channel = channel;
            this.recordCode = recordCode;
            this.providerCode = providerCode;
            this.originalCode = originalCode;
            this.bookingCode = bookingCode;
            this.fieldName = fieldName;
            this.transactionType = transactionType;
            this.paymentMethod = paymentMethod;
            this.recordedBy = recordedBy;
        }

        private static FinancialEvent from(PaymentTransaction transaction, BigDecimal signedAmount) {
            boolean refund = transaction.getTransactionType() == PaymentTransactionType.REFUND;
            EventKind kind = refund ? EventKind.REFUND
                    : transaction.getPaymentChannel() == PaymentChannel.VNPAY
                    ? EventKind.ONLINE_COLLECTION : EventKind.ONSITE_COLLECTION;
            Booking booking = transaction.getBooking();
            return new FinancialEvent(transaction.getPaidAt(), transaction.getTxnRef(), null, booking,
                    kind, signedAmount, transaction.getPaymentChannel(), transaction.getTxnRef(),
                    transaction.getProviderTxnNo(),
                    transaction.getOriginalTransaction() == null ? null : transaction.getOriginalTransaction().getTxnRef(),
                    booking == null ? null : booking.getBookingCode(),
                    booking == null || booking.getField() == null ? null : booking.getField().getName(),
                    refund ? "Hoàn bên ngoài" : "Thu tiền", channelName(transaction.getPaymentChannel()),
                    transaction.getRecordedBy() == null ? null : transaction.getRecordedBy().getFullName());
        }

        private static FinancialEvent from(FinancialRecord record, BigDecimal signedAmount) {
            EventKind kind = switch (record.getRecordType()) {
                case COLLECTION -> record.getPaymentChannel() == PaymentChannel.VNPAY
                        ? EventKind.ONLINE_COLLECTION : EventKind.ONSITE_COLLECTION;
                case DECREASE_ADJUSTMENT -> EventKind.ADJUSTMENT;
                case EXTERNAL_REFUND -> EventKind.REFUND;
            };
            Booking booking = record.getBooking();
            FootballField field = record.getField() != null ? record.getField()
                    : booking == null ? null : booking.getField();
            String originalCode = record.getOriginalFinancialRecord() != null
                    ? record.getOriginalFinancialRecord().getRecordCode()
                    : record.getOriginalPaymentTransaction() != null
                    ? record.getOriginalPaymentTransaction().getTxnRef() : null;
            String type = switch (record.getRecordType()) {
                case COLLECTION -> "Thu tiền";
                case DECREASE_ADJUSTMENT -> "Điều chỉnh giảm";
                case EXTERNAL_REFUND -> "Hoàn bên ngoài";
            };
            return new FinancialEvent(record.getVerifiedAt(), record.getRecordCode(), record.getId(), booking,
                    kind, signedAmount, record.getPaymentChannel(), record.getRecordCode(),
                    null, originalCode, booking == null ? null : booking.getBookingCode(),
                    field == null ? null : field.getName(), type, channelName(record.getPaymentChannel()),
                    record.getRecordedBy() == null ? null : record.getRecordedBy().getFullName());
        }

        private LocalDateTime recordedAt() {
            return recordedAt;
        }

        private String sortCode() {
            return sortCode;
        }

        private FinancialTransactionRow toRow(boolean fullyAllocated, String facilityName) {
            return new FinancialTransactionRow(recordedAt, recordCode, providerCode, originalCode, bookingCode,
                    facilityName, fieldName, transactionType, paymentMethod, amount,
                    fullyAllocated ? "Gắn với đơn hợp lệ" : "Chưa phân bổ", recordedBy);
        }

        private static String channelName(PaymentChannel channel) {
            if (channel == null) return "Không xác định";
            return switch (channel) {
                case VNPAY -> "VNPay";
                case CASH_AT_COUNTER -> "Tiền mặt";
                case VIETQR -> "Chuyển khoản ngân hàng";
            };
        }
    }
}
