package com.example.football.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.*;

import java.time.LocalTime;

@Entity
@Table(name = "operating_hours")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class OperatingHours {

    public static final long SINGLETON_ID = 1L;

    @Id
    private Long id;

    @Column(name = "opening_time", nullable = false)
    private LocalTime openingTime;

    @Column(name = "closing_time", nullable = false)
    private LocalTime closingTime;

    @PrePersist
    @PreUpdate
    protected void applyDefaults() {
        if (id == null) id = SINGLETON_ID;
        if (openingTime == null) openingTime = LocalTime.of(7, 0);
        if (closingTime == null) closingTime = LocalTime.of(22, 0);
    }
}
