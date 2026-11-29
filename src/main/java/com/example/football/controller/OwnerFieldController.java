package com.example.football.controller;

import com.example.football.entity.FootballField;
import com.example.football.entity.TimeSlot;
import com.example.football.entity.Booking;
import com.example.football.enums.FieldStatus;
import com.example.football.enums.FieldType;
import com.example.football.form.FieldForm;
import com.example.football.form.HolidayDateForm;
import com.example.football.form.OperatingHoursForm;
import com.example.football.form.TimeSlotForm;
import com.example.football.service.FootballFieldService;
import com.example.football.service.HolidayDateService;
import com.example.football.service.MaintenancePeriod;
import com.example.football.service.OperatingHoursService;
import com.example.football.service.PromotionService;
import com.example.football.service.TimeSlotService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.util.Map;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/owner")
@PreAuthorize("hasRole('OWNER')")
@RequiredArgsConstructor
public class OwnerFieldController {

    private final FootballFieldService fieldService;
    private final TimeSlotService timeSlotService;
    private final OperatingHoursService operatingHoursService;
    private final HolidayDateService holidayDateService;

    // =========================================================================
    // 1. QUẢN LÝ SÂN BÓNG
    // =========================================================================

    @GetMapping("/fields")
    public String listFields(Model model) {
        var fields = fieldService.getAllFieldsForOwner();
        Map<Long, java.util.List<Booking>> upcomingBookings = fields.stream()
                .collect(Collectors.toMap(FootballField::getId,
                        field -> fieldService.getUpcomingBookingsForField(field.getId())));
        model.addAttribute("fields", fields);
        model.addAttribute("upcomingBookings", upcomingBookings);
        return "owner/field-list";
    }

    @GetMapping("/fields/new")
    public String showNewFieldForm(Model model) {
        if (!model.containsAttribute("fieldForm")) {
            model.addAttribute("fieldForm", FieldForm.builder()
                    .fieldType(FieldType.SAN_5)
                    .build());
        }
        model.addAttribute("fieldTypes", FieldType.values());
        model.addAttribute("isEdit", false);
        return "owner/field-form";
    }

    @GetMapping("/fields/edit/{id}")
    public String showEditFieldForm(@PathVariable("id") Long id, Model model) {
        FootballField field = fieldService.getFieldById(id);
        FieldForm form = FieldForm.builder()
                .id(field.getId())
                .fieldCode(field.getFieldCode())
                .name(field.getName())
                .fieldType(field.getFieldType())
                .basePricePerSlot(field.getBasePricePerSlot())
                .weekendPricePerSlot(field.getWeekendPricePerSlot())
                .holidayPricePerSlot(field.getHolidayPricePerSlot())
                .description(field.getDescription())
                .existingImageUrl(field.getImageUrl())
                .playingSurface(field.getPlayingSurface())
                .amenities(field.getAmenities())
                .build();

        model.addAttribute("fieldForm", form);
        model.addAttribute("fieldTypes", FieldType.values());
        model.addAttribute("isEdit", true);
        model.addAttribute("priceHistory", fieldService.getPriceHistory(id));
        return "owner/field-form";
    }

    @PostMapping("/fields/save")
    public String saveField(@Valid @ModelAttribute("fieldForm") FieldForm fieldForm,
                            BindingResult bindingResult,
                            Authentication authentication,
                            Model model,
                            RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            model.addAttribute("fieldTypes", FieldType.values());
            model.addAttribute("isEdit", fieldForm.getId() != null);
            if (fieldForm.getId() != null) {
                model.addAttribute("priceHistory", fieldService.getPriceHistory(fieldForm.getId()));
            }
            return "owner/field-form";
        }

        try {
            fieldService.saveOrUpdateField(fieldForm, authentication.getName());
            redirectAttributes.addFlashAttribute("successMessage",
                    fieldForm.getId() != null
                            ? "Cập nhật thông tin sân bóng thành công!"
                            : "Thêm sân bóng mới thành công!");
            return "redirect:/owner/fields";
        } catch (IllegalArgumentException | IllegalStateException ex) {
            model.addAttribute("errorMessage", ex.getMessage());
            model.addAttribute("fieldTypes", FieldType.values());
            model.addAttribute("isEdit", fieldForm.getId() != null);
            if (fieldForm.getId() != null) {
                model.addAttribute("priceHistory", fieldService.getPriceHistory(fieldForm.getId()));
            }
            return "owner/field-form";
        }
    }

    /**
     * Chuyển sân giữa trạng thái đang khai thác và ngừng khai thác.
     */
    @PostMapping("/fields/status/{id}")
    public String changeFieldStatus(@PathVariable("id") Long id,
                                    @RequestParam("status") FieldStatus status,
                                    Authentication authentication,
                                    RedirectAttributes redirectAttributes) {
        try {
            fieldService.changeFieldStatus(id, status, authentication.getName());
            redirectAttributes.addFlashAttribute("successMessage",
                    "Đã chuyển trạng thái sân bóng sang: " + status.getDisplayName());
        } catch (IllegalArgumentException | IllegalStateException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/owner/fields";
    }

    @GetMapping("/fields/{id}/maintenance")
    public String manageMaintenance(@PathVariable("id") Long fieldId, Model model) {
        model.addAttribute("field", fieldService.getFieldById(fieldId));
        model.addAttribute("timeSlots", timeSlotService.getAllTimeSlots());
        model.addAttribute("maintenancePeriods", fieldService.getMaintenancePeriodsByField(fieldId));
        model.addAttribute("minDate", LocalDate.now(PromotionService.VN_ZONE));
        return "owner/maintenance-manage";
    }

    @PostMapping("/fields/maintenance")
    public String createMaintenanceLog(@RequestParam("fieldId") Long fieldId,
                                       @RequestParam("startDate") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                                       @RequestParam("endDate") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
                                       @RequestParam(value = "timeSlotId", required = false) Long timeSlotId,
                                       @RequestParam("reason") String reason,
                                       Authentication authentication,
                                       RedirectAttributes redirectAttributes) {
        try {
            var affectedBookings = fieldService.createMaintenanceSchedule(
                    fieldId, startDate, endDate, timeSlotId, reason, authentication.getName());
            if (affectedBookings.isEmpty()) {
                redirectAttributes.addFlashAttribute("successMessage",
                        "Đã tạm khóa lịch từ " + startDate + " đến " + endDate + ".");
            } else {
                redirectAttributes.addFlashAttribute("warningMessage",
                        "Đã tạm khóa lịch. Có " + affectedBookings.size()
                                + " đơn đặt sân trong khoảng này cần liên hệ/xử lý: "
                                + affectedBookings.stream().map(Booking::getBookingCode)
                                .collect(Collectors.joining(", ")));
            }
        } catch (IllegalArgumentException | IllegalStateException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/owner/fields/" + fieldId + "/maintenance";
    }

    @PostMapping("/fields/maintenance/unlock")
    public String unlockMaintenance(@RequestParam("fieldId") Long fieldId,
                                    @RequestParam("startDate") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                                    @RequestParam("endDate") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
                                    @RequestParam(value = "timeSlotId", required = false) Long timeSlotId,
                                    @RequestParam("reason") String reason,
                                    RedirectAttributes redirectAttributes) {
        try {
            fieldService.unlockMaintenanceSchedule(fieldId, startDate, endDate, timeSlotId, reason);
            redirectAttributes.addFlashAttribute("successMessage", "Đã mở khóa lịch đã chọn.");
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/owner/fields/" + fieldId + "/maintenance";
    }

    // =========================================================================
    // 2. QUẢN LÝ KHUNG GIỜ ĐÁ & PHỤ PHÍ GIỜ VÀNG
    // =========================================================================

    @GetMapping("/timeslots")
    public String manageTimeSlots(@RequestParam(value = "editId", required = false) Long editId,
                                  Model model) {
        populateTimeSlots(model);

        if (!model.containsAttribute("timeSlotForm")) {
            if (editId != null) {
                TimeSlot slot = timeSlotService.getTimeSlotById(editId);
                model.addAttribute("timeSlotForm", TimeSlotForm.builder()
                        .id(slot.getId())
                        .startTime(slot.getStartTime())
                        .endTime(slot.getEndTime())
                        .peakHourExtraFee(slot.getPeakHourExtraFee())
                        .active(slot.isActive())
                        .build());
            } else {
                model.addAttribute("timeSlotForm", new TimeSlotForm());
            }
        }
        populateTimeSlotSettings(model);
        return "owner/timeslot-manage";
    }

    @PostMapping("/timeslots/save")
    public String saveTimeSlot(@Valid @ModelAttribute("timeSlotForm") TimeSlotForm timeSlotForm,
                               BindingResult bindingResult,
                               Model model,
                               RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            populateTimeSlots(model);
            populateTimeSlotSettings(model);
            return "owner/timeslot-manage";
        }

        try {
            timeSlotService.saveOrUpdateTimeSlot(timeSlotForm);
            redirectAttributes.addFlashAttribute("successMessage", "Lưu thông tin ca đá & phụ phí giờ vàng thành công!");
            return "redirect:/owner/timeslots";
        } catch (IllegalArgumentException | IllegalStateException ex) {
            model.addAttribute("errorMessage", ex.getMessage());
            populateTimeSlots(model);
            populateTimeSlotSettings(model);
            return "owner/timeslot-manage";
        }
    }

    @PostMapping("/timeslots/toggle/{id}")
    public String toggleTimeSlot(@PathVariable("id") Long id,
                                 RedirectAttributes redirectAttributes) {
        var affectedBookings = timeSlotService.toggleActiveStatus(id);
        if (affectedBookings.isEmpty()) {
            redirectAttributes.addFlashAttribute("successMessage", "Đã cập nhật trạng thái hoạt động của khung giờ!");
        } else {
            redirectAttributes.addFlashAttribute("warningMessage",
                    "Đã tắt ca. Có " + affectedBookings.size() + " đơn sắp tới bị ảnh hưởng: "
                            + affectedBookings.stream().map(Booking::getBookingCode).collect(Collectors.joining(", ")));
        }
        return "redirect:/owner/timeslots";
    }

    @PostMapping("/timeslots/delete/{id}")
    public String deleteTimeSlot(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            timeSlotService.deleteTimeSlot(id);
            redirectAttributes.addFlashAttribute("successMessage", "Đã xóa ca đá.");
        } catch (IllegalArgumentException | IllegalStateException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/owner/timeslots";
    }

    @PostMapping("/timeslots/operating-hours")
    public String updateOperatingHours(@ModelAttribute OperatingHoursForm form,
                                       RedirectAttributes redirectAttributes) {
        try {
            operatingHoursService.updateOperatingHours(form);
            redirectAttributes.addFlashAttribute("successMessage", "Đã cập nhật giờ mở cửa và đóng cửa.");
        } catch (IllegalArgumentException | IllegalStateException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/owner/timeslots";
    }

    @PostMapping("/holidays")
    public String addHoliday(@Valid @ModelAttribute HolidayDateForm form,
                             BindingResult bindingResult,
                             RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Ngày lễ không hợp lệ.");
            return "redirect:/owner/timeslots";
        }
        try {
            holidayDateService.addHoliday(form);
            redirectAttributes.addFlashAttribute("successMessage", "Đã khai báo ngày lễ.");
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/owner/timeslots";
    }

    @PostMapping("/holidays/delete/{id}")
    public String deleteHoliday(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            holidayDateService.deleteHoliday(id);
            redirectAttributes.addFlashAttribute("successMessage", "Đã xóa ngày lễ.");
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/owner/timeslots";
    }

    private void populateTimeSlotSettings(Model model) {
        model.addAttribute("operatingHours", operatingHoursService.getOperatingHours());
        model.addAttribute("holidayDates", holidayDateService.getAllHolidays());
        if (!model.containsAttribute("holidayDateForm")) {
            model.addAttribute("holidayDateForm", new HolidayDateForm());
        }
    }

    private void populateTimeSlots(Model model) {
        var timeSlots = timeSlotService.getAllTimeSlots();
        model.addAttribute("timeSlots", timeSlots);
        model.addAttribute("upcomingBookingsBySlot", timeSlots.stream()
                .collect(Collectors.toMap(TimeSlot::getId,
                        slot -> timeSlotService.getUpcomingBookingsForTimeSlot(slot.getId()))));
    }
}
