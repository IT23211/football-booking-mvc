package com.example.football.entity;

import com.example.football.enums.FinancialRecordStatus;
import com.example.football.enums.FinancialRecordType;
import com.example.football.enums.PaymentChannel;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "financial_records", indexes = {
        @Index(name = "idx_financial_record_period", columnList = "status, verified_at"),
        @Index(name = "idx_financial_record_owner_period", columnList = "owner_id, status, verified_at"),
        @Index(name = "idx_financial_record_original_payment", columnList = "original_payment_transaction_id"),
        @Index(name = "idx_financial_record_refund_queue", columnList = "owner_id, record_type, status, created_at")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FinancialRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "record_code", nullable = false, unique = true, length = 50)
    private String recordCode;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false, foreignKey = @ForeignKey(name = "fk_financial_record_owner"))
    private User owner;

    @Enumerated(EnumType.STRING)
    @Column(name = "record_type", nullable = false, length = 24)
    private FinancialRecordType recordType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    @Builder.Default
    private FinancialRecordStatus status = FinancialRecordStatus.PENDING;

    @Column(name = "amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_channel", length = 25)
    private PaymentChannel paymentChannel;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "booking_id", foreignKey = @ForeignKey(name = "fk_financial_record_booking"))
    private Booking booking;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "field_id", foreignKey = @ForeignKey(name = "fk_financial_record_field"))
    private FootballField field;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "original_payment_transaction_id",
            foreignKey = @ForeignKey(name = "fk_financial_record_original_payment"))
    private PaymentTransaction originalPaymentTransaction;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "original_financial_record_id",
            foreignKey = @ForeignKey(name = "fk_financial_record_original_record"))
    private FinancialRecord originalFinancialRecord;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "recorded_by", foreignKey = @ForeignKey(name = "fk_financial_record_recorder"))
    private User recordedBy;

    @Column(name = "reference_code", length = 100)
    private String referenceCode;

    @Column(name = "description", length = 500)
    private String description;

    @Column(name = "verified_at")
    private LocalDateTime verifiedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
        }
    }
}
