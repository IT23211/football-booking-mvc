package com.example.football.form;

import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalTime;

@Data
public class OperatingHoursForm {

    @NotNull(message = "Vui lòng chọn giờ mở cửa")
    @DateTimeFormat(pattern = "HH:mm")
    private LocalTime openingTime;

    @NotNull(message = "Vui lòng chọn giờ đóng cửa")
    @DateTimeFormat(pattern = "HH:mm")
    private LocalTime closingTime;
}
