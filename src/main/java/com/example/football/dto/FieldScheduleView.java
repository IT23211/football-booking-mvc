package com.example.football.dto;

import com.example.football.entity.FootballField;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.time.LocalTime;
import java.util.List;

@Data
@AllArgsConstructor
public class FieldScheduleView {

    private LocalTime openingTime;
    private LocalTime closingTime;
    private List<LocalTime> timeMarkers;
    private List<Row> rows;

    @Data
    @AllArgsConstructor
    public static class Row {
        private FootballField field;
        private List<Cell> cells;
    }

    @Data
    @AllArgsConstructor
    public static class Cell {
        private String status;
        private String label;
        private String cssClass;
        private String title;
    }
}
