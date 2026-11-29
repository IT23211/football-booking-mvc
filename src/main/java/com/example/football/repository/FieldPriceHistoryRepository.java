package com.example.football.repository;

import com.example.football.entity.FieldPriceHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FieldPriceHistoryRepository extends JpaRepository<FieldPriceHistory, Long> {

    List<FieldPriceHistory> findByField_IdOrderByChangedAtDesc(Long fieldId);
}
