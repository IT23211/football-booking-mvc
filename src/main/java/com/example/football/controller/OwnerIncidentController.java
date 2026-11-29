package com.example.football.controller;

import com.example.football.enums.IncidentContactStatus;
import com.example.football.service.FieldIncidentService;
import com.example.football.service.FootballFieldService;
import com.example.football.service.TimeSlotService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;

@Controller
@RequestMapping("/owner/incidents")
@PreAuthorize("hasRole('OWNER')")
@RequiredArgsConstructor
public class OwnerIncidentController {

    private final FieldIncidentService incidentService;
    private final FootballFieldService fieldService;
    private final TimeSlotService timeSlotService;

    @GetMapping
    public String listIncidents(Model model) {
        model.addAttribute("incidents", incidentService.getAllIncidents());
        model.addAttribute("fields", fieldService.getAllFieldsForOwner());
        model.addAttribute("timeSlots", timeSlotService.getAllTimeSlots());
        model.addAttribute("today", LocalDate.now());
        return "owner/incident-manage";
    }

    @PostMapping
    public String createIncident(@RequestParam("fieldId") Long fieldId,
                                 @RequestParam("incidentDate")
                                 @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate incidentDate,
                                 @RequestParam(value = "timeSlotId", required = false) Long timeSlotId,
                                 @RequestParam("reason") String reason,
                                 Authentication authentication,
                                 RedirectAttributes redirectAttributes) {
        try {
            var incident = incidentService.createIncident(
                    fieldId, incidentDate, timeSlotId, reason, authentication.getName());
            redirectAttributes.addFlashAttribute("successMessage",
                    "Đã lập hồ sơ sự cố. Các đơn bị ảnh hưởng: "
                            + incidentService.getAffectedBookings(incident.getId()).size());
            return "redirect:/owner/incidents/" + incident.getId();
        } catch (IllegalArgumentException | IllegalStateException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            return "redirect:/owner/incidents";
        }
    }

    @GetMapping("/{incidentId}")
    public String incidentDetails(@PathVariable Long incidentId, Model model) {
        model.addAttribute("incident", incidentService.getIncident(incidentId));
        model.addAttribute("affectedBookings", incidentService.getAffectedBookings(incidentId));
        model.addAttribute("contactStatuses", IncidentContactStatus.values());
        return "owner/incident-detail";
    }

    @PostMapping("/{incidentId}/bookings/{bookingId}/contact")
    public String updateContact(@PathVariable Long incidentId,
                                @PathVariable Long bookingId,
                                @RequestParam("contactStatus") IncidentContactStatus contactStatus,
                                @RequestParam(value = "contactNote", required = false) String contactNote,
                                Authentication authentication,
                                RedirectAttributes redirectAttributes) {
        try {
            incidentService.updateCustomerContact(incidentId, bookingId, contactStatus,
                    contactNote, authentication.getName());
            redirectAttributes.addFlashAttribute("successMessage", "Đã lưu trạng thái và nội dung liên hệ khách.");
        } catch (IllegalArgumentException | IllegalStateException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/owner/incidents/" + incidentId;
    }

    @PostMapping("/{incidentId}/bookings/{bookingId}/cancel")
    public String cancelAffectedBooking(@PathVariable Long incidentId,
                                        @PathVariable Long bookingId,
                                        Authentication authentication,
                                        RedirectAttributes redirectAttributes) {
        try {
            incidentService.cancelAffectedBooking(incidentId, bookingId, authentication.getName());
            redirectAttributes.addFlashAttribute("successMessage",
                    "Đã hủy đơn do sự cố và ghi nhận hoàn tiền 100% (nếu khách đã thanh toán). Khung giờ vẫn bị khóa.");
        } catch (IllegalArgumentException | IllegalStateException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/owner/incidents/" + incidentId;
    }
}
