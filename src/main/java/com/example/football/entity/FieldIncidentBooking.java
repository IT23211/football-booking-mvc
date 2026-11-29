package com.example.football.entity;

import com.example.football.enums.IncidentContactStatus;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "field_incident_bookings",
        uniqueConstraints = @UniqueConstraint(name = "uk_incident_booking", columnNames = {"incident_id", "booking_id"}),
        indexes = @Index(name = "idx_incident_booking_incident", columnList = "incident_id"))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FieldIncidentBooking {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "incident_id", nullable = false, foreignKey = @ForeignKey(name = "fk_incident_booking_incident"))
    private FieldIncident incident;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "booking_id", nullable = false, foreignKey = @ForeignKey(name = "fk_incident_booking_booking"))
    private Booking booking;

    @Enumerated(EnumType.STRING)
    @Column(name = "contact_status", nullable = false, length = 20)
    @Builder.Default
    private IncidentContactStatus contactStatus = IncidentContactStatus.PENDING;

    @Column(name = "contact_note", length = 500)
    private String contactNote;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "contacted_by", foreignKey = @ForeignKey(name = "fk_incident_booking_contacted_by"))
    private User contactedBy;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
    }
}
