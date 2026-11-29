package com.example.football.enums;

public enum ReportPeriod {
    WEEK("Tuần"),
    MONTH("Tháng"),
    QUARTER("Quý"),
    YEAR("Năm");

    private final String displayName;

    ReportPeriod(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
