package com.example.football.entity;

import com.example.football.enums.FieldStatus;
import com.example.football.enums.FieldType;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "football_fields", indexes = {
        @Index(name = "idx_fields_type_status", columnList = "field_type, status")
}, uniqueConstraints = @UniqueConstraint(name = "uk_field_name", columnNames = "name"))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FootballField {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "field_code", nullable = false, unique = true, length = 20)
    private String fieldCode;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "field_type", nullable = false, length = 20)
    @Builder.Default
    private FieldType fieldType = FieldType.SAN_7;

    @Column(name = "base_price_per_slot", nullable = false, precision = 12, scale = 2)
    private BigDecimal basePricePerSlot;

    @Column(name = "weekend_price_per_slot", nullable = false, precision = 12, scale = 2)
    private BigDecimal weekendPricePerSlot;

    @Column(name = "holiday_price_per_slot", nullable = false, precision = 12, scale = 2)
    private BigDecimal holidayPricePerSlot;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "playing_surface", length = 100)
    private String playingSurface;

    @Column(name = "amenities", columnDefinition = "TEXT")
    private String amenities;

    @Column(name = "image_url", length = 255)
    private String imageUrl;

    @OneToMany(mappedBy = "field", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("displayOrder ASC")
    @Builder.Default
    private List<FootballFieldImage> images = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private FieldStatus status = FieldStatus.ACTIVE;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by", foreignKey = @ForeignKey(name = "fk_field_created_by"))
    private User createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (this.createdAt == null) {
            this.createdAt = now;
        }
        this.updatedAt = now;
        if (this.status == null) {
            this.status = FieldStatus.ACTIVE;
        }
        applyDefaultPrices();
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
        applyDefaultPrices();
    }

    private void applyDefaultPrices() {
        if (this.weekendPricePerSlot == null) {
            this.weekendPricePerSlot = this.basePricePerSlot;
        }
        if (this.holidayPricePerSlot == null) {
            this.holidayPricePerSlot = this.basePricePerSlot;
        }
    }
}
