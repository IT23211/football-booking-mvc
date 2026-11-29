package com.example.football;

import com.example.football.config.SecurityConfig;
import com.example.football.controller.*;
import com.example.football.dto.FieldScheduleView;
import com.example.football.dto.FinancialTransactionRow;
import com.example.football.dto.RevenueReport;
import com.example.football.dto.RevenueChartPoint;
import com.example.football.dto.RefundQueueItem;
import com.example.football.entity.*;
import com.example.football.enums.*;
import com.example.football.exception.GlobalExceptionHandler;
import com.example.football.integration.payment.PaymentController;
import com.example.football.integration.payment.VnPayService;
import com.example.football.security.*;
import com.example.football.service.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = {
        AuthController.class,
        HomeController.class,
        CustomerBookingController.class,
        ProfileController.class,
        OwnerDashboardController.class,
        OwnerFieldController.class,
        OwnerBookingController.class,
        OwnerPromotionController.class,
        OwnerScheduleController.class,
        OwnerFinanceController.class,
        PromotionApiController.class,
        OwnerUserController.class,
        PaymentController.class
})
@Import({
        SecurityConfig.class,
        LoginSuccessHandler.class,
        LoginFailureHandler.class,
        CustomAccessDeniedHandler.class,
        LoginAttemptService.class,
        GlobalExceptionHandler.class
})
class ControllerAndSecurityIntegrationTests {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private UserService userService;

    @MockBean
    private FootballFieldService fieldService;

    @MockBean
    private TimeSlotService timeSlotService;

    @MockBean
    private BookingService bookingService;

    @MockBean
    private AuditLogService auditLogService;

    @MockBean
    private VnPayService vnPayService;

    @MockBean
    private PromotionService promotionService;

    @MockBean
    private FieldPricingService fieldPricingService;

    @MockBean
    private OperatingHoursService operatingHoursService;

    @MockBean
    private HolidayDateService holidayDateService;

    @MockBean
    private FieldScheduleService fieldScheduleService;

    @MockBean
    private FinancialReportService financialReportService;

    @MockBean
    private CustomUserDetailsService customUserDetailsService;

    @Test
    @DisplayName("1. Render trang chủ (/) và trang chi tiết sân (/fields/1) bằng Thymeleaf không lỗi")
    void testHomeAndFieldDetailRendering() throws Exception {
        FootballField sampleField = FootballField.builder()
                .id(1L)
                .fieldCode("SAN-5-A1")
                .name("Sân A1 - Cỏ Nhân Tạo")
                .fieldType(FieldType.SAN_5)
                .basePricePerSlot(new BigDecimal("300000.00"))
                .weekendPricePerSlot(new BigDecimal("350000.00"))
                .holidayPricePerSlot(new BigDecimal("400000.00"))
                .description("Sân cỏ tiêu chuẩn")
                .imageUrl("https://example.com/field.jpg")
                .status(FieldStatus.ACTIVE)
                .build();

        TimeSlot slot1 = TimeSlot.builder()
                .id(1L)
                .slotName("Ca Chiều (16:00 - 17:30)")
                .startTime(LocalTime.of(16, 0))
                .endTime(LocalTime.of(17, 30))
                .peakHourExtraFee(new BigDecimal("0.00"))
                .active(true)
                .build();

        TimeSlot slot2 = TimeSlot.builder()
                .id(2L)
                .slotName("Ca Giờ Vàng (17:30 - 19:00)")
                .startTime(LocalTime.of(17, 30))
                .endTime(LocalTime.of(19, 0))
                .peakHourExtraFee(new BigDecimal("100000.00"))
                .active(true)
                .build();

        when(fieldService.searchFieldsForCustomer(any(), any())).thenReturn(List.of(sampleField));
        when(fieldService.getFieldById(1L)).thenReturn(sampleField);
        when(timeSlotService.getActiveTimeSlots()).thenReturn(List.of(slot1, slot2));
        when(bookingService.getBookedTimeSlotIds(eq(1L), any(LocalDate.class))).thenReturn(List.of(1L));
        when(fieldPricingService.getPriceForDate(eq(sampleField), any(LocalDate.class)))
                .thenReturn(new BigDecimal("300000"));

        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(view().name("customer/index"));

        mockMvc.perform(get("/fields/1"))
                .andExpect(status().isOk())
                .andExpect(view().name("customer/field-detail"));
    }

    @Test
    @DisplayName("2. Render các trang xác thực (/auth/login, /auth/register, /auth/verify-otp)")
    void testAuthPagesRendering() throws Exception {
        mockMvc.perform(get("/auth/login"))
                .andExpect(status().isOk())
                .andExpect(view().name("auth/login"));

        mockMvc.perform(get("/auth/register"))
                .andExpect(status().isOk())
                .andExpect(view().name("auth/register"));

        mockMvc.perform(get("/auth/verify-otp").param("email", "khachhang1@gmail.com"))
                .andExpect(status().isOk())
                .andExpect(view().name("auth/verify-otp"));

        mockMvc.perform(get("/auth/forgot-password"))
                .andExpect(status().isOk())
                .andExpect(view().name("auth/forgot-password"));

        mockMvc.perform(get("/auth/forgot-password").param("step", "reset").param("email", "khachhang1@gmail.com"))
                .andExpect(status().isOk())
                .andExpect(view().name("auth/forgot-password"));
    }

    @Test
    @DisplayName("3. Kiểm tra bảo mật Chặn leo thang đặc quyền: ROLE_CUSTOMER truy cập /owner/** bị chặn 403")
    @WithMockUser(username = "khachhang1", roles = {"CUSTOMER"})
    void testCustomerCannotAccessOwnerZone() throws Exception {
        mockMvc.perform(get("/owner/dashboard"))
                .andExpect(status().isForbidden())
                .andExpect(forwardedUrl("/auth/access-denied"));

        mockMvc.perform(get("/owner/promotions"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/owner/reports/export"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "owner", roles = {"OWNER"})
    void financePagesRenderForOwner() throws Exception {
        Booking refundBooking = Booking.builder().id(1L).bookingCode("BK-REFUND")
                .customerName("Khách thử").customerPhone("0900000000")
                .bookingDate(LocalDate.of(2026, 11, 30))
                .cancelReason("Sự cố sân")
                .field(FootballField.builder().id(2L).name("Sân thử").build())
                .build();
        PaymentTransaction pendingRefund = PaymentTransaction.builder().id(3L).booking(refundBooking)
                .txnRef("BK-REFUND-R").transactionType(PaymentTransactionType.REFUND)
                .paymentChannel(PaymentChannel.VNPAY).status(TransactionStatus.PENDING)
                .amount(new BigDecimal("80000")).createdAt(LocalDateTime.of(2026, 11, 29, 10, 0))
                .build();
        when(financialReportService.getOwnerPaymentHistory("owner")).thenReturn(List.of(pendingRefund));
        when(financialReportService.getPendingRefunds("owner")).thenReturn(List.of(new RefundQueueItem(
                pendingRefund, LocalDateTime.of(2026, 12, 2, 10, 0), false)));
        when(financialReportService.getRevenueReport(eq(ReportPeriod.MONTH), any(LocalDate.class),
                isNull(), eq("owner"))).thenReturn(emptyRevenueReport());

        mockMvc.perform(get("/owner/payments"))
                .andExpect(status().isOk())
                .andExpect(view().name("owner/payment-history"));
        mockMvc.perform(get("/owner/refunds"))
                .andExpect(status().isOk())
                .andExpect(view().name("owner/refund-manage"));
        mockMvc.perform(get("/owner/reports").param("date", "2026-11-29"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/owner/dashboard?period=MONTH&date=2026-11-29"));
        byte[] emptyWorkbook = mockMvc.perform(get("/owner/reports/export")
                        .param("period", "MONTH")
                        .param("date", "2026-11-29"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString(".xlsx")))
                .andExpect(header().string("Content-Type",
                        org.hamcrest.Matchers.startsWith("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")))
                .andReturn().getResponse().getContentAsByteArray();
        try (org.apache.poi.xssf.usermodel.XSSFWorkbook workbook =
                     new org.apache.poi.xssf.usermodel.XSSFWorkbook(new ByteArrayInputStream(emptyWorkbook))) {
            org.junit.jupiter.api.Assertions.assertEquals(2, workbook.getNumberOfSheets());
            org.junit.jupiter.api.Assertions.assertEquals(0, workbook.getSheet("Giao dịch").getLastRowNum());
            org.junit.jupiter.api.Assertions.assertEquals("Thời điểm ghi nhận",
                    workbook.getSheet("Giao dịch").getRow(0).getCell(0).getStringCellValue());
        }
    }

    @Test
    @WithMockUser(username = "owner", roles = {"OWNER"})
    void revenueExportHasExactlyTwoSheetsAndSanitizesFormulaStrings() throws Exception {
        RevenueReport report = revenueReportWithTransaction("=HYPERLINK(\"https://invalid\")");
        when(financialReportService.getRevenueReport(eq(ReportPeriod.MONTH), any(LocalDate.class),
                isNull(), eq("owner"))).thenReturn(report);

        byte[] contents = mockMvc.perform(get("/owner/reports/export").param("period", "MONTH")
                        .param("date", "2026-11-29"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();

        try (org.apache.poi.xssf.usermodel.XSSFWorkbook workbook =
                     new org.apache.poi.xssf.usermodel.XSSFWorkbook(new ByteArrayInputStream(contents))) {
            org.junit.jupiter.api.Assertions.assertEquals(2, workbook.getNumberOfSheets());
            org.junit.jupiter.api.Assertions.assertEquals("Tổng hợp", workbook.getSheetName(0));
            org.junit.jupiter.api.Assertions.assertEquals("Giao dịch", workbook.getSheetName(1));
            org.junit.jupiter.api.Assertions.assertEquals("Cơ sở kiểm thử / '=HYPERLINK(\"https://invalid\")",
                    workbook.getSheetAt(1).getRow(1).getCell(4).getStringCellValue());
        }
    }

    @Test
    @WithMockUser(username = "customer", roles = {"CUSTOMER"})
    void customerPaymentHistoryPageRenders() throws Exception {
        when(financialReportService.getCustomerPaymentHistory("customer")).thenReturn(List.of());
        mockMvc.perform(get("/booking/payment-history"))
                .andExpect(status().isOk())
                .andExpect(view().name("customer/payment-history"));
    }

    @Test
    @DisplayName("4. Kiểm tra ROLE_OWNER truy cập và render toàn bộ trang quản trị (/owner/**) thành công")
    @WithMockUser(username = "owner", roles = {"OWNER"})
    void testOwnerCanAccessAndRenderOwnerPages() throws Exception {
        when(bookingService.getDailyRevenue(any(LocalDate.class), eq("owner"))).thenReturn(new BigDecimal("1500000"));
        when(bookingService.getMonthlyRevenue(any(LocalDate.class), eq("owner"))).thenReturn(new BigDecimal("25000000"));
        when(bookingService.getTotalForfeitedRevenue(eq("owner"))).thenReturn(new BigDecimal("400000"));
        when(bookingService.getBookingsForOwnerDashboard(eq("owner"), any(LocalDate.class), isNull()))
                .thenReturn(List.of());
        when(financialReportService.getRevenueReport(eq(ReportPeriod.MONTH), any(LocalDate.class),
                isNull(), eq("owner"))).thenReturn(emptyRevenueReport());
        FootballField ownerField = FootballField.builder()
                .id(1L)
                .fieldCode("SAN-5-A1")
                .name("Sân A1")
                .fieldType(FieldType.SAN_5)
                .basePricePerSlot(new BigDecimal("300000.00"))
                .weekendPricePerSlot(new BigDecimal("350000.00"))
                .holidayPricePerSlot(new BigDecimal("400000.00"))
                .description("Sân cỏ")
                .imageUrl("/images/field.jpg")
                .status(FieldStatus.ACTIVE)
                .build();
        TimeSlot upcomingSlot = TimeSlot.builder().id(2L).slotName("Ca tối")
                .startTime(LocalTime.of(18, 0)).endTime(LocalTime.of(19, 30))
                .active(true).build();
        Booking upcomingBooking = Booking.builder().id(7L).bookingCode("BK-UPCOMING")
                .bookingDate(LocalDate.now().plusDays(1))
                .customerName("Khách đặt sân")
                .timeSlot(upcomingSlot)
                .status(BookingStatus.CONFIRMED)
                .build();
        when(fieldService.getAllFieldsForOwner("owner")).thenReturn(List.of(ownerField));
        when(fieldService.getUpcomingBookingsForField(1L)).thenReturn(List.of(upcomingBooking));
        when(fieldService.getFieldById(1L)).thenReturn(ownerField);
        when(fieldService.getMaintenancePeriodsByField(1L)).thenReturn(List.of(
                new MaintenancePeriod(LocalDate.now(), LocalDate.now(), null, null, null, "Bảo dưỡng")));
        when(fieldService.getAllActiveFields()).thenReturn(List.of());
        when(timeSlotService.getAllTimeSlots()).thenReturn(List.of());
        when(timeSlotService.getActiveTimeSlots()).thenReturn(List.of());
        when(operatingHoursService.getOperatingHours()).thenReturn(OperatingHours.builder()
                .id(OperatingHours.SINGLETON_ID).openingTime(LocalTime.of(7, 0))
                .closingTime(LocalTime.of(22, 0)).build());
        when(holidayDateService.getAllHolidays()).thenReturn(List.of());
        when(fieldScheduleService.getSchedule(any(LocalDate.class))).thenReturn(
                new FieldScheduleView(LocalTime.of(7, 0), LocalTime.of(22, 0),
                        List.of(LocalTime.of(7, 0)), List.of()));
        when(auditLogService.getRecentSecurityLogs()).thenReturn(List.of());

        mockMvc.perform(get("/owner/dashboard"))
                .andExpect(status().isOk())
                .andExpect(view().name("owner/dashboard"));

        mockMvc.perform(get("/owner/fields"))
                .andExpect(status().isOk())
                .andExpect(view().name("owner/field-list"));

        mockMvc.perform(get("/owner/fields/edit/1"))
                .andExpect(status().isOk())
                .andExpect(view().name("owner/field-form"));

        mockMvc.perform(get("/owner/fields/1/maintenance"))
                .andExpect(status().isOk())
                .andExpect(view().name("owner/maintenance-manage"));

        mockMvc.perform(get("/owner/fields/new"))
                .andExpect(status().isOk())
                .andExpect(view().name("owner/field-form"));

        mockMvc.perform(get("/owner/timeslots"))
                .andExpect(status().isOk())
                .andExpect(view().name("owner/timeslot-manage"));

        mockMvc.perform(get("/owner/schedule").param("date", "2026-11-30"))
                .andExpect(status().isOk())
                .andExpect(view().name("owner/schedule"));

        mockMvc.perform(get("/owner/bookings"))
                .andExpect(status().isOk())
                .andExpect(view().name("owner/booking-manage"));

        mockMvc.perform(get("/owner/bookings/counter-new"))
                .andExpect(status().isOk())
                .andExpect(view().name("owner/counter-booking-form"));

        User sampleUser = User.builder()
                .id(1L)
                .username("khachhang1")
                .fullName("Nguyễn Văn A")
                .email("khachhang1@gmail.com")
                .phone("0901234567")
                .role(Role.ROLE_CUSTOMER)
                .emailVerified(true)
                .enabled(true)
                .strikeCount(0)
                .failedAttempt(0)
                .build();
        when(userService.searchUsersForAdmin(any(), any())).thenReturn(List.of(sampleUser));
        when(userService.getById(1L)).thenReturn(sampleUser);
        when(userService.getByUsername("owner")).thenReturn(sampleUser);
        when(bookingService.getBookingsByUsername(any())).thenReturn(List.of());

        mockMvc.perform(get("/owner/users"))
                .andExpect(status().isOk())
                .andExpect(view().name("owner/user-list"));

        mockMvc.perform(get("/owner/users/1"))
                .andExpect(status().isOk())
                .andExpect(view().name("owner/user-detail"));

        mockMvc.perform(get("/profile"))
                .andExpect(status().isOk())
                .andExpect(view().name("customer/profile"));

        when(promotionService.searchOwnerPromotions(eq(1L), any(), any())).thenReturn(List.of());
        mockMvc.perform(get("/owner/promotions"))
                .andExpect(status().isOk())
                .andExpect(view().name("owner/promotions"));
    }

    private RevenueReport emptyRevenueReport() {
        return new RevenueReport(ReportPeriod.MONTH, LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), LocalDateTime.of(2026, 12, 1, 0, 0),
                LocalDateTime.of(2026, 11, 30, 12, 0), "Cơ sở kiểm thử", null, "Tất cả sân",
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                null, 0, BigDecimal.ZERO, List.of(), List.of(), List.of());
    }

    private RevenueReport revenueReportWithTransaction(String name) {
        return new RevenueReport(ReportPeriod.MONTH, LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), LocalDateTime.of(2026, 12, 1, 0, 0),
                LocalDateTime.of(2026, 11, 30, 12, 0), "Cơ sở kiểm thử", null, "Tất cả sân",
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                null, 0, BigDecimal.ZERO, List.of(new RevenueChartPoint("11/2026", BigDecimal.ZERO, 0)),
                List.of(), List.of(new FinancialTransactionRow(LocalDateTime.of(2026, 11, 20, 10, 0),
                        "TX-1", null, null, "BK-1", "Cơ sở kiểm thử", name, "Thu tiền", "VNPay",
                        new BigDecimal("1000"), "Gắn với đơn hợp lệ", "Owner")));
    }

    @Test
    @DisplayName("5. API xem trước khuyến mại công khai và bước xác thực lại Chủ sân")
    void testPromotionPreviewAndOwnerReauth() throws Exception {
        when(promotionService.previewPromotion(eq(1L), any(LocalDate.class), any(LocalTime.class),
                any(LocalTime.class), eq("SANG15"), any()))
                .thenReturn(new com.example.football.form.PromotionPreviewResult(
                        true, "Mã khuyến mại có thể áp dụng", "SANG15",
                        new BigDecimal("300000"), new BigDecimal("45000"),
                        new BigDecimal("255000"), 1));

        mockMvc.perform(get("/api/promotions/preview")
                        .param("fieldId", "1")
                        .param("date", "2026-11-26")
                        .param("startTime", "06:00")
                        .param("endTime", "07:30")
                        .param("code", "SANG15"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applicable").value(true))
                .andExpect(jsonPath("$.discountAmount").value(45000));
        org.mockito.Mockito.verify(userService, org.mockito.Mockito.never()).getByUsername("anonymousUser");

        when(promotionService.reauthenticate(eq("owner"), eq("123456aA@"), any())).thenReturn(true);
        mockMvc.perform(post("/owner/promotions/reauth")
                        .with(csrf())
                        .param("password", "123456aA@")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user("owner").roles("OWNER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }

    @Test
    @DisplayName("5. Kiểm tra bảo mật CSRF: POST không có CSRF token bị từ chối 403, POST /auth/logout có CSRF xóa phiên thành công")
    @WithMockUser(username = "khachhang1", roles = {"CUSTOMER"})
    void testCsrfProtectionAndPostLogout() throws Exception {
        // POST /booking/cancel/1 không có CSRF token -> 403 Forbidden
        mockMvc.perform(post("/booking/cancel/1"))
                .andExpect(status().isForbidden());

        // POST /auth/logout kèm CSRF token -> Redirect về /auth/login?logout=true
        mockMvc.perform(post("/auth/logout").with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/auth/login?logout=true"));
    }
}
