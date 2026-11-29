package com.example.football.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "field_price_history", indexes = {
        @Index(name = "idx_price_history_field_date", columnList = "field_id, changed_at")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FieldPriceHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "field_id", nullable = false, foreignKey = @ForeignKey(name = "fk_price_history_field"))
    private FootballField field;

    @Column(name = "weekday_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal weekdayPrice;

    @Column(name = "weekend_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal weekendPrice;

    @Column(name = "holiday_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal holidayPrice;

    @Column(name = "new_weekday_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal newWeekdayPrice;

    @Column(name = "new_weekend_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal newWeekendPrice;

    @Column(name = "new_holiday_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal newHolidayPrice;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "changed_by", nullable = false, foreignKey = @ForeignKey(name = "fk_price_history_user"))
    private User changedBy;

    @Column(name = "changed_at", nullable = false, updatable = false)
    private LocalDateTime changedAt;

    @PrePersist
    protected void onCreate() {
        if (changedAt == null) {
            changedAt = LocalDateTime.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
        }
    }
}
