package com.example.football.controller;

import com.example.football.service.FieldScheduleService;
import com.example.football.service.PromotionService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.LocalDate;

@Controller
@RequestMapping("/owner/schedule")
@PreAuthorize("hasRole('OWNER')")
@RequiredArgsConstructor
public class OwnerScheduleController {

    private final FieldScheduleService fieldScheduleService;

    @GetMapping
    public String schedule(@RequestParam(value = "date", required = false)
                           @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                           Model model) {
        LocalDate selectedDate = date == null ? LocalDate.now(PromotionService.VN_ZONE) : date;
        model.addAttribute("selectedDate", selectedDate);
        model.addAttribute("schedule", fieldScheduleService.getSchedule(selectedDate));
        return "owner/schedule";
    }
}
