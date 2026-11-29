package com.example.football.controller;

import com.example.football.dto.RevenueFieldRow;
import com.example.football.dto.RevenueReport;
import com.example.football.enums.ReportPeriod;
import com.example.football.service.FinancialReportService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Controller
@RequestMapping("/owner")
@PreAuthorize("hasRole('OWNER')")
@RequiredArgsConstructor
public class OwnerFinanceController {
    private static final DateTimeFormatter FILE_DATE = DateTimeFormatter.BASIC_ISO_DATE;
    private static final DateTimeFormatter FILE_TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Logger log = LoggerFactory.getLogger(OwnerFinanceController.class);
    private final FinancialReportService financialReportService;

    @GetMapping("/payments")
    public String paymentHistory(Authentication authentication, Model model) {
        model.addAttribute("transactions", financialReportService.getOwnerPaymentHistory(authentication.getName()));
        return "owner/payment-history";
    }

    @GetMapping("/refunds")
    public String refunds(Authentication authentication, Model model) {
        model.addAttribute("refunds", financialReportService.getPendingRefunds(authentication.getName()));
        model.addAttribute("refundSlaDays", financialReportService.getRefundSlaDays());
        return "owner/refund-manage";
    }

    @PostMapping("/refunds/{id}/confirm")
    public String confirmRefund(@PathVariable Long id,
                                @RequestParam BigDecimal amount,
                                Authentication authentication,
                                RedirectAttributes redirectAttributes) {
        try {
            financialReportService.confirmRefund(id, amount, authentication.getName());
            redirectAttributes.addFlashAttribute("successMessage", "Đã ghi nhận hoàn tiền thành công.");
        } catch (IllegalArgumentException | IllegalStateException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/owner/refunds";
    }

    @GetMapping("/reports")
    public String redirectLegacyRevenueReport(@RequestParam(defaultValue = "MONTH") ReportPeriod period,
                                              @RequestParam(required = false)
                                              @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                                              RedirectAttributes redirectAttributes) {
        redirectAttributes.addAttribute("period", period);
        if (date != null) {
            redirectAttributes.addAttribute("date", date.toString());
        }
        return "redirect:/owner/dashboard";
    }

    @GetMapping("/reports/export")
    public ResponseEntity<byte[]> exportRevenueReport(
            @RequestParam(defaultValue = "MONTH") ReportPeriod period,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) Long fieldId,
            Authentication authentication) {
        try {
            RevenueReport report = financialReportService.getRevenueReport(period, date, fieldId,
                    authentication.getName());
            byte[] file = createWorkbook(report);
            String filename = "doanh-thu-" + period.name().toLowerCase() + "-"
                    + report.getFrom().format(FILE_DATE) + "-" + report.getTo().format(FILE_DATE) + ".xlsx";
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                    .contentType(MediaType.parseMediaType(
                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                    .body(file);
        } catch (IOException | RuntimeException exception) {
            log.error("Could not export owner revenue report", exception);
            return ResponseEntity.internalServerError()
                    .contentType(MediaType.TEXT_PLAIN)
                    .body("Không xuất được tệp, vui lòng thử lại".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    private byte[] createWorkbook(RevenueReport report) throws IOException {
        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            CellStyle headerStyle = workbook.createCellStyle();
            Font headerFont = workbook.createFont();
            headerFont.setBold(true);
            headerStyle.setFont(headerFont);
            CellStyle amountStyle = workbook.createCellStyle();
            amountStyle.setDataFormat(workbook.createDataFormat().getFormat("#,##0"));
            CellStyle decimalStyle = workbook.createCellStyle();
            decimalStyle.setDataFormat(workbook.createDataFormat().getFormat("#,##0.0"));

            Sheet summary = workbook.createSheet("Tổng hợp");
            writeText(summary.createRow(0), 0, "Báo cáo doanh thu");
            writeText(summary.createRow(1), 0, "Cơ sở");
            writeText(summary.getRow(1), 1, report.getFacilityName());
            writeText(summary.createRow(2), 0, "Kỳ thống kê");
            writeText(summary.getRow(2), 1, report.getPeriod().getDisplayName());
            writeText(summary.createRow(3), 0, "Phạm vi");
            writeText(summary.getRow(3), 1, report.getSelectedFieldName());
            writeText(summary.createRow(4), 0, "Từ ngày");
            writeText(summary.getRow(4), 1, report.getFrom().toString());
            writeText(summary.createRow(5), 0, "Đến ngày (bao gồm)");
            writeText(summary.getRow(5), 1, report.getTo().toString());
            writeText(summary.createRow(6), 0, "Thời điểm xuất / chốt dữ liệu");
            writeText(summary.getRow(6), 1, report.getAsOf()
                    .format(FILE_TIMESTAMP)
                    + " Asia/Ho_Chi_Minh (UTC+07:00)");
            String[] labels = {
                    "ThuOnline", "ThuTaiSan", "DieuChinhGiam", "HoanNgoaiDaGhiNhan", "ThuRongGhiNhan",
                    "ThuRongGanDonHopLe", "KhoanThuChuaPhanBo", "KhoanCanHoanChuaXuLy",
                    "ThuRongGanDonKyTruoc", "ChenhLech", "TyLeThayDoi (%)", "Số đơn hoàn thành",
                    "Tổng giờ thuê hoàn thành"
            };
            double[] values = {
                    amountValue(report.getOnlineRevenue()), amountValue(report.getOnsiteRevenue()),
                    amountValue(report.getDecreaseAdjustments()), amountValue(report.getExternalRefunds()),
                    amountValue(report.getNetRevenue()), amountValue(report.getValidOrderNetRevenue()),
                    amountValue(report.getUnallocatedNetRevenue()), amountValue(report.getPendingRefundLiability()),
                    amountValue(report.getPreviousValidOrderNetRevenue()), amountValue(report.getChangeAmount()),
                    report.getChangePercent() == null ? Double.NaN : report.getChangePercent().doubleValue(),
                    report.getCompletedOrders(), amountValue(report.getCompletedHours())
            };
            for (int i = 0; i < labels.length; i++) {
                Row row = summary.createRow(i + 8);
                writeText(row, 0, labels[i]);
                if (i == 10 && report.getChangePercent() == null) {
                    writeText(row, 1, "—");
                } else {
                    Cell amount = row.createCell(1);
                    if (i == 12) {
                        amount.setCellValue(report.getCompletedHours().doubleValue());
                        amount.setCellStyle(decimalStyle);
                    } else {
                        amount.setCellValue(values[i]);
                        amount.setCellStyle(i == 10 ? decimalStyle : amountStyle);
                    }
                }
            }
            int fieldHeaderIndex = labels.length + 10;
            writeText(summary.createRow(fieldHeaderIndex), 0, "Thống kê theo sân");
            String[] fieldHeaders = {"Tên sân", "Mã sân", "Số đơn hoàn thành",
                    "Giờ thuê hoàn thành", "Thu ròng được phân bổ"};
            Row fieldHeader = summary.createRow(fieldHeaderIndex + 1);
            for (int i = 0; i < fieldHeaders.length; i++) {
                writeText(fieldHeader, i, fieldHeaders[i]);
                fieldHeader.getCell(i).setCellStyle(headerStyle);
            }
            List<RevenueFieldRow> fieldRows = report.getFieldRows();
            for (int i = 0; i < fieldRows.size(); i++) {
                RevenueFieldRow item = fieldRows.get(i);
                Row row = summary.createRow(fieldHeaderIndex + 2 + i);
                writeText(row, 0, item.getFieldName());
                writeText(row, 1, item.getFieldCode());
                row.createCell(2).setCellValue(item.getCompletedOrders());
                setDecimal(row.createCell(3), item.getCompletedHours(), decimalStyle);
                setAmount(row.createCell(4), item.getAllocatedNetRevenue(), amountStyle);
            }
            int unallocatedRowIndex = fieldHeaderIndex + 2 + fieldRows.size();
            Row unallocatedRow = summary.createRow(unallocatedRowIndex);
            writeText(unallocatedRow, 0, "Khoản thu chưa phân bổ");
            setAmount(unallocatedRow.createCell(4), report.getUnallocatedNetRevenue(), amountStyle);
            for (int i = 0; i < 5; i++) summary.autoSizeColumn(i);

            Sheet transactions = workbook.createSheet("Giao dịch");
            String[] headers = {"Thời điểm ghi nhận", "Mã giao dịch / mã bản ghi",
                    "Mã giao dịch gốc", "Mã đơn / yêu cầu", "Cơ sở và sân liên quan",
                    "Loại giao dịch", "Phương thức", "Số tiền ghi nhận (VNĐ)",
                    "Tình trạng phân bổ", "Người ghi nhận"};
            Row header = transactions.createRow(0);
            for (int i = 0; i < headers.length; i++) {
                writeText(header, i, headers[i]);
                header.getCell(i).setCellStyle(headerStyle);
            }
            for (int i = 0; i < report.getTransactions().size(); i++) {
                var item = report.getTransactions().get(i);
                Row row = transactions.createRow(i + 1);
                writeText(row, 0, item.getRecordedAt()
                        .format(FILE_TIMESTAMP)
                        + " Asia/Ho_Chi_Minh (UTC+07:00)");
                String transactionCode = item.getRecordCode();
                if (item.getProviderTransactionCode() != null && !item.getProviderTransactionCode().isBlank()) {
                    transactionCode += " / " + item.getProviderTransactionCode();
                }
                writeText(row, 1, transactionCode);
                writeText(row, 2, item.getOriginalRecordCode());
                writeText(row, 3, item.getBookingCode());
                String safeFacility = sanitizeExcelText(item.getFacilityName());
                String safeField = sanitizeExcelText(item.getFieldName());
                writeText(row, 4, item.getFieldName() == null
                        ? safeFacility : safeFacility + " / " + safeField);
                writeText(row, 5, item.getTransactionType());
                writeText(row, 6, item.getPaymentMethod());
                setAmount(row.createCell(7), item.getSignedAmount(), amountStyle);
                writeText(row, 8, item.getAllocationStatus());
                writeText(row, 9, item.getRecordedBy());
            }
            for (int i = 0; i < headers.length; i++) transactions.autoSizeColumn(i);
            workbook.write(output);
            return output.toByteArray();
        }
    }

    private void writeText(Row row, int column, String value) {
        Cell cell = row.createCell(column, CellType.STRING);
        cell.setCellValue(sanitizeExcelText(value));
    }

    private String sanitizeExcelText(String value) {
        if (value == null || value.isEmpty()) return "";
        if ("=+-@\t\r\n".indexOf(value.charAt(0)) >= 0) return "'" + value;
        int firstNonWhitespace = 0;
        while (firstNonWhitespace < value.length() && Character.isWhitespace(value.charAt(firstNonWhitespace))) {
            firstNonWhitespace++;
        }
        if (firstNonWhitespace < value.length()
                && "=+-@\t\r\n".indexOf(value.charAt(firstNonWhitespace)) >= 0) {
            return "'" + value;
        }
        return value;
    }

    private double amountValue(java.math.BigDecimal amount) {
        return amount.setScale(0, java.math.RoundingMode.HALF_UP).doubleValue();
    }

    private void setAmount(Cell cell, java.math.BigDecimal amount, CellStyle style) {
        cell.setCellValue(amountValue(amount));
        cell.setCellStyle(style);
    }

    private void setDecimal(Cell cell, java.math.BigDecimal amount, CellStyle style) {
        cell.setCellValue(amount.doubleValue());
        cell.setCellStyle(style);
    }
}
