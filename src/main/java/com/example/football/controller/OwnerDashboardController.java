package com.example.football.controller;

import com.example.football.entity.Booking;
import com.example.football.enums.BookingStatus;
import com.example.football.enums.ReportPeriod;
import com.example.football.service.AuditLogService;
import com.example.football.service.BookingService;
import com.example.football.service.FinancialReportService;
import com.example.football.service.FootballFieldService;
import com.example.football.service.PromotionService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;

import java.time.LocalDate;
import java.util.List;

@Controller
@RequestMapping("/owner")
@PreAuthorize("hasRole('OWNER')")
@RequiredArgsConstructor
public class OwnerDashboardController {

    private final BookingService bookingService;
    private final FootballFieldService fieldService;
    private final AuditLogService auditLogService;
    private final FinancialReportService financialReportService;

    @GetMapping({"", "/", "/dashboard"})
    public String dashboard(@RequestParam(defaultValue = "MONTH") ReportPeriod period,
                            @RequestParam(required = false)
                            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                            @RequestParam(required = false) Long fieldId,
                            Authentication authentication,
                            Model model) {
        String ownerUsername = authentication.getName();
        LocalDate today = LocalDate.now(PromotionService.VN_ZONE);
        LocalDate selectedDate = date == null ? today : date;

        long totalBookings = bookingService.countTotalBookings(ownerUsername);
        long pendingBookings = bookingService.countBookingsByStatus(ownerUsername, BookingStatus.PENDING_PAYMENT);
        long confirmedBookings = bookingService.countBookingsByStatus(ownerUsername, BookingStatus.CONFIRMED)
                + bookingService.countBookingsByStatus(ownerUsername, BookingStatus.ARRIVED)
                + bookingService.countBookingsByStatus(ownerUsername, BookingStatus.NO_SHOW_PENDING);
        long completedBookings = bookingService.countBookingsByStatus(ownerUsername, BookingStatus.COMPLETED);
        long cancelledOrNoShowBookings = bookingService.countBookingsByStatus(ownerUsername, BookingStatus.CANCELLED_NO_REFUND)
                + bookingService.countBookingsByStatus(ownerUsername, BookingStatus.CANCELLED_REFUND_PENDING)
                + bookingService.countBookingsByStatus(ownerUsername, BookingStatus.CANCELLED_REFUNDED)
                + bookingService.countBookingsByStatus(ownerUsername, BookingStatus.NO_SHOW)
                + bookingService.countBookingsByStatus(ownerUsername, BookingStatus.NO_SHOW_COMPLETE);
        var ownerFields = fieldService.getAllFieldsForOwner(ownerUsername);
        int totalFields = ownerFields.size();

        List<Booking> todayBookings = bookingService.getBookingsForOwnerDashboard(ownerUsername, today, null);

        model.addAttribute("today", today);
        model.addAttribute("totalBookings", totalBookings);
        model.addAttribute("pendingBookings", pendingBookings);
        model.addAttribute("confirmedBookings", confirmedBookings);
        model.addAttribute("completedBookings", completedBookings);
        model.addAttribute("cancelledOrNoShowBookings", cancelledOrNoShowBookings);
        model.addAttribute("totalFields", totalFields);
        model.addAttribute("todayBookings", todayBookings);
        model.addAttribute("securityLogs", auditLogService.getRecentSecurityLogs());
        model.addAttribute("report", financialReportService.getRevenueReport(period, selectedDate, fieldId,
                ownerUsername));
        model.addAttribute("periods", ReportPeriod.values());
        model.addAttribute("selectedDate", selectedDate);
        model.addAttribute("reportFields", ownerFields);
        model.addAttribute("selectedFieldId", fieldId);

        return "owner/dashboard";
    }
}
