package com.example.football.service;

import com.example.football.entity.FieldMaintenanceLog;
import com.example.football.entity.FootballFieldImage;
import com.example.football.entity.FootballField;
import com.example.football.entity.FieldPriceHistory;
import com.example.football.entity.TimeSlot;
import com.example.football.entity.User;
import com.example.football.entity.Booking;
import com.example.football.entity.BookingStatusHistory;
import com.example.football.enums.BookingStatus;
import com.example.football.enums.PaymentStatus;
import com.example.football.enums.FieldStatus;
import com.example.football.enums.FieldType;
import com.example.football.form.FieldForm;
import com.example.football.repository.BookingRepository;
import com.example.football.repository.BookingStatusHistoryRepository;
import com.example.football.repository.FieldMaintenanceLogRepository;
import com.example.football.repository.FootballFieldRepository;
import com.example.football.repository.FieldPriceHistoryRepository;
import com.example.football.repository.TimeSlotRepository;
import com.example.football.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class FootballFieldService {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final FootballFieldRepository fieldRepository;
    private final FieldMaintenanceLogRepository maintenanceLogRepository;
    private final TimeSlotRepository timeSlotRepository;
    private final UserRepository userRepository;
    private final BookingRepository bookingRepository;
    private final BookingStatusHistoryRepository bookingStatusHistoryRepository;
    private final PromotionService promotionService;
    private final FieldPriceHistoryRepository priceHistoryRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.upload.field-images-dir:src/main/resources/static/images/fields}")
    private String uploadDir;

    @Transactional(readOnly = true)
    public List<FootballField> searchFieldsForCustomer(FieldType fieldType, String keyword) {
        return fieldRepository.searchAvailableFields(fieldType, keyword);
    }

    @Transactional(readOnly = true)
    public List<FootballField> getAllActiveFields() {
        return fieldRepository.findByStatusOrderByIdAsc(FieldStatus.ACTIVE);
    }

    @Transactional(readOnly = true)
    public List<FootballField> getAllFieldsForOwner() {
        return fieldRepository.findAllByOrderByIdDesc();
    }

    @Transactional(readOnly = true)
    public List<FootballField> getAllFieldsForOwner(String ownerUsername) {
        return fieldRepository.findByCreatedBy_UsernameOrderByIdDesc(ownerUsername);
    }

    @Transactional(readOnly = true)
    public FootballField getFieldById(Long id) {
        return fieldRepository.findWithImagesById(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy sân bóng với mã ID: " + id));
    }

    @Transactional
    public FootballField saveOrUpdateField(FieldForm form, String ownerUsername) {
        String normalizedName = form.getName().trim();
        FootballField field;
        User owner = ownerUsername == null ? null : userRepository.findByUsername(ownerUsername)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy tài khoản Chủ sân."));

        if (form.getId() != null) {
            field = fieldRepository.findByIdWithLock(form.getId())
                    .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy sân bóng với mã ID: " + form.getId()));
            if (fieldRepository.existsByNameIgnoreCaseAndIdNot(normalizedName, field.getId())) {
                throw new IllegalArgumentException("Tên sân bóng '" + normalizedName + "' đã tồn tại!");
            }
            if (field.getFieldType() != form.getFieldType()) {
                LocalDateTime now = LocalDateTime.now(VN_ZONE);
                if (bookingRepository.existsValidFutureBookingForField(field.getId(),
                        now.toLocalDate(), now.toLocalTime(), now)) {
                    throw new IllegalStateException("Không thể đổi loại sân vì sân đang có đơn đặt hợp lệ trong tương lai.");
                }
            }
            if (pricesChanged(field, form)) {
                if (owner == null || form.getCurrentPassword() == null
                        || !passwordEncoder.matches(form.getCurrentPassword(), owner.getPassword())) {
                    throw new IllegalArgumentException("Mật khẩu hiện tại không chính xác; chưa lưu thay đổi giá.");
                }
                priceHistoryRepository.save(FieldPriceHistory.builder()
                        .field(field)
                        .weekdayPrice(field.getBasePricePerSlot())
                        .weekendPrice(field.getWeekendPricePerSlot())
                        .holidayPrice(field.getHolidayPricePerSlot())
                        .newWeekdayPrice(form.getBasePricePerSlot())
                        .newWeekendPrice(form.getWeekendPricePerSlot())
                        .newHolidayPrice(form.getHolidayPricePerSlot())
                        .changedBy(owner)
                        .build());
            }
        } else {
            if (form.getFieldCode() == null || form.getFieldCode().isBlank()) {
                throw new IllegalArgumentException("Mã sân bóng không được để trống.");
            }
            String normalizedCode = form.getFieldCode().trim().toUpperCase();
            if (fieldRepository.existsByFieldCode(normalizedCode)) {
                throw new IllegalArgumentException("Mã sân bóng '" + normalizedCode + "' đã tồn tại!");
            }
            if (fieldRepository.existsByNameIgnoreCase(normalizedName)) {
                throw new IllegalArgumentException("Tên sân bóng '" + normalizedName + "' đã tồn tại!");
            }
            field = new FootballField();
            field.setFieldCode(normalizedCode);
            field.setStatus(FieldStatus.ACTIVE);
            if (owner != null) field.setCreatedBy(owner);
        }

        field.setName(normalizedName);
        field.setFieldType(form.getFieldType());
        field.setBasePricePerSlot(form.getBasePricePerSlot());
        field.setWeekendPricePerSlot(form.getWeekendPricePerSlot());
        field.setHolidayPricePerSlot(form.getHolidayPricePerSlot());
        field.setDescription(form.getDescription() != null ? form.getDescription().trim() : "");
        field.setPlayingSurface(trimToNull(form.getPlayingSurface()));
        field.setAmenities(trimToNull(form.getAmenities()));

        List<MultipartFile> imageFiles = nonEmptyFiles(form.getImageFiles());
        if (form.getId() == null && imageFiles.isEmpty()) {
            throw new IllegalArgumentException("Vui lòng tải lên ít nhất một ảnh sân bóng.");
        }
        if (imageFiles.size() > 10) {
            throw new IllegalArgumentException("Mỗi sân chỉ được tải lên tối đa 10 ảnh.");
        }
        if (!imageFiles.isEmpty()) {
            int coverIndex = form.getCoverImageIndex() == null ? 0 : form.getCoverImageIndex();
            if (coverIndex < 0 || coverIndex >= imageFiles.size()) {
                throw new IllegalArgumentException("Vui lòng chọn ảnh bìa trong số ảnh đã tải lên.");
            }
            field.getImages().clear();
            List<String> imageUrls = new ArrayList<>();
            for (int i = 0; i < imageFiles.size(); i++) {
                imageUrls.add(storeFieldImage(imageFiles.get(i)));
            }
            field.setImageUrl(imageUrls.get(coverIndex));
            for (int i = 0; i < imageUrls.size(); i++) {
                field.getImages().add(FootballFieldImage.builder()
                        .field(field)
                        .imageUrl(imageUrls.get(i))
                        .displayOrder(i)
                        .build());
            }
        } else if (field.getImageUrl() == null || field.getImageUrl().isBlank()) {
            field.setImageUrl("https://images.unsplash.com/photo-1529900748604-07564a03e7a6?auto=format&fit=crop&w=900&q=80");
        }

        FootballField saved = fieldRepository.save(field);
        log.info("[OWNER FIELD CRUD] Đã lưu sân bóng id={}, code='{}', name='{}', status={}",
                saved.getId(), saved.getFieldCode(), saved.getName(), saved.getStatus());
        return saved;
    }

    @Transactional(readOnly = true)
    public List<FieldPriceHistory> getPriceHistory(Long fieldId) {
        return priceHistoryRepository.findByField_IdOrderByChangedAtDesc(fieldId);
    }

    private boolean pricesChanged(FootballField field, FieldForm form) {
        return different(field.getBasePricePerSlot(), form.getBasePricePerSlot())
                || different(field.getWeekendPricePerSlot(), form.getWeekendPricePerSlot())
                || different(field.getHolidayPricePerSlot(), form.getHolidayPricePerSlot());
    }

    private boolean different(java.math.BigDecimal left, java.math.BigDecimal right) {
        return left == null ? right != null : right == null || left.compareTo(right) != 0;
    }

    @Transactional
    public void changeFieldStatus(Long id, FieldStatus newStatus) {
        changeFieldStatus(id, newStatus, null);
    }

    @Transactional
    public void changeFieldStatus(Long id, FieldStatus newStatus, String ownerUsername) {
        if (newStatus == null) {
            throw new IllegalArgumentException("Trạng thái sân không hợp lệ.");
        }
        FootballField field = fieldRepository.findByIdWithLock(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy sân bóng với mã ID: " + id));
        if (newStatus == FieldStatus.INACTIVE && field.getStatus() != FieldStatus.INACTIVE) {
            LocalDate today = LocalDate.now(VN_ZONE);
            LocalDateTime now = LocalDateTime.now(VN_ZONE);
            User owner = ownerUsername == null ? null : userRepository.findByUsername(ownerUsername).orElse(null);
            for (Booking booking : bookingRepository.findUpcomingBookingsForField(id, today, now)) {
                if (booking.getStatus() == BookingStatus.PENDING_PAYMENT
                        && booking.getPaymentStatus() == PaymentStatus.UNPAID) {
                    BookingStatus previousStatus = booking.getStatus();
                    booking.setStatus(BookingStatus.CANCELLED_NO_REFUND);
                    booking.setCancelledBy(owner);
                    booking.setCancelReason("Tự động hủy do sân ngừng khai thác.");
                    bookingStatusHistoryRepository.save(BookingStatusHistory.builder()
                            .booking(booking)
                            .previousStatus(previousStatus)
                            .newStatus(BookingStatus.CANCELLED_NO_REFUND)
                            .actorName(ownerUsername == null || ownerUsername.isBlank() ? "SYSTEM" : ownerUsername)
                            .reason(booking.getCancelReason())
                            .build());
                    promotionService.releaseReservation(booking.getId());
                }
            }
        }
        field.setStatus(newStatus);
        fieldRepository.save(field);
        log.info("[OWNER FIELD STATUS] Chuyển trạng thái sân id={} ('{}') sang {}",
                field.getId(), field.getName(), newStatus);
    }

    @Transactional(readOnly = true)
    public List<Booking> getUpcomingBookingsForField(Long fieldId) {
        LocalDateTime now = LocalDateTime.now(VN_ZONE);
        return bookingRepository.findUpcomingBookingsForField(fieldId, now.toLocalDate(), now).stream()
                .filter(booking -> !LocalDateTime.of(booking.getBookingDate(),
                        booking.getEffectiveSlotStartTime()).isBefore(now))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<Booking> getBookingsAffectedByMaintenance(Long fieldId,
                                                          LocalDate startDate,
                                                          LocalDate endDate,
                                                          Long timeSlotId) {
        if (startDate == null || endDate == null || endDate.isBefore(startDate)) {
            return List.of();
        }
        return upcomingBookings(fieldId).stream()
                .filter(booking -> !booking.getBookingDate().isBefore(startDate)
                        && !booking.getBookingDate().isAfter(endDate)
                        && (timeSlotId == null || Objects.equals(
                        booking.getTimeSlot().getId(), timeSlotId)))
                .toList();
    }

    @Transactional
    public List<Booking> createMaintenanceSchedule(Long fieldId,
                                                   LocalDate startDate,
                                                   LocalDate endDate,
                                                   Long timeSlotId,
                                                   String reason,
                                                   String ownerUsername) {
        LocalDate today = LocalDate.now(VN_ZONE);
        if (startDate == null || endDate == null || startDate.isBefore(today) || endDate.isBefore(startDate)) {
            throw new IllegalArgumentException("Khoảng ngày tạm khóa không hợp lệ hoặc nằm trong quá khứ.");
        }
        if (timeSlotId != null) {
            TimeSlot slot = timeSlotRepository.findById(timeSlotId)
                    .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy khung giờ cần tạm khóa."));
            if (startDate.equals(today) && !LocalDateTime.of(today, slot.getStartTime())
                    .isAfter(LocalDateTime.now(VN_ZONE))) {
                throw new IllegalArgumentException("Không thể tạm khóa khung giờ đã bắt đầu hoặc đã qua.");
            }
        }
        FootballField field = fieldRepository.findByIdWithLock(fieldId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy sân bóng với mã ID: " + fieldId));
        List<Booking> affectedBookings = getBookingsAffectedByMaintenance(fieldId, startDate, endDate, timeSlotId);
        String normalizedReason = reason == null ? "" : reason.trim();
        if (normalizedReason.isBlank()) {
            throw new IllegalArgumentException("Vui lòng nhập lý do tạm khóa.");
        }
        if (normalizedReason.length() > 255) {
            throw new IllegalArgumentException("Lý do tạm khóa tối đa 255 ký tự.");
        }

        List<FieldMaintenanceLog> existingLogs =
                maintenanceLogRepository.findByFieldIdAndDateRange(fieldId, startDate, endDate);
        LocalDate current = startDate;
        while (!current.isAfter(endDate)) {
            LocalDate date = current;
            boolean alreadyBlocked = existingLogs.stream().anyMatch(existing ->
                    existing.getMaintenanceDate().equals(date)
                            && (existing.getTimeSlot() == null || timeSlotId == null
                            || Objects.equals(existing.getTimeSlot().getId(), timeSlotId)));
            if (alreadyBlocked) {
                throw new IllegalArgumentException("Ngày " + current
                        + " đã có khung giờ tạm khóa trùng hoặc bao phủ lựa chọn này.");
            }
            current = current.plusDays(1);
        }

        User owner = userRepository.findByUsername(ownerUsername)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy tài khoản Chủ sân!"));
        TimeSlot slot = timeSlotId == null ? null : timeSlotRepository.findById(timeSlotId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy khung giờ cần tạm khóa."));
        current = startDate;
        while (!current.isAfter(endDate)) {
            maintenanceLogRepository.save(FieldMaintenanceLog.builder()
                    .field(field)
                    .maintenanceDate(current)
                    .timeSlot(slot)
                    .reason(normalizedReason)
                    .createdBy(owner)
                    .build());
            current = current.plusDays(1);
        }
        return affectedBookings;
    }

    @Transactional
    public void unlockMaintenanceSchedule(Long fieldId,
                                          LocalDate startDate,
                                          LocalDate endDate,
                                          Long timeSlotId,
                                          String reason) {
        if (startDate == null || endDate == null || endDate.isBefore(startDate)) {
            throw new IllegalArgumentException("Khoảng thời gian mở khóa không hợp lệ.");
        }
        List<FieldMaintenanceLog> logs =
                maintenanceLogRepository.findByFieldIdAndDateRange(fieldId, startDate, endDate);
        List<FieldMaintenanceLog> toRemove = logs.stream()
                .filter(item -> item.getIncident() == null)
                .filter(item -> Objects.equals(item.getTimeSlot() == null ? null : item.getTimeSlot().getId(),
                        timeSlotId) && Objects.equals(item.getReason(), reason))
                .toList();
        if (toRemove.isEmpty()) {
            throw new IllegalArgumentException("Không tìm thấy lịch tạm khóa cần mở.");
        }
        maintenanceLogRepository.deleteAll(toRemove);
    }

    @Transactional(readOnly = true)
    public List<MaintenancePeriod> getMaintenancePeriodsByField(Long fieldId) {
        Set<String> seenLogs = new HashSet<>();
        List<FieldMaintenanceLog> logs = maintenanceLogRepository.findByFieldIdOrderByMaintenanceDateDesc(fieldId)
                .stream()
                .filter(entry -> seenLogs.add(entry.getMaintenanceDate() + "|"
                        + (entry.getTimeSlot() == null ? "" : entry.getTimeSlot().getId())
                        + "|" + entry.getReason()))
                .sorted(Comparator.comparing(FieldMaintenanceLog::getMaintenanceDate))
                .toList();
        List<MaintenancePeriod> periods = new ArrayList<>();
        for (FieldMaintenanceLog logEntry : logs) {
            Long slotId = logEntry.getTimeSlot() == null ? null : logEntry.getTimeSlot().getId();
            String slotName = logEntry.getTimeSlot() == null ? null : logEntry.getTimeSlot().getSlotName();
            String timeRange = logEntry.getTimeSlot() == null ? null
                    : logEntry.getTimeSlot().getStartTime() + " - " + logEntry.getTimeSlot().getEndTime();
            if (!periods.isEmpty()) {
                MaintenancePeriod previous = periods.get(periods.size() - 1);
                if (Objects.equals(previous.getTimeSlotId(), slotId)
                        && Objects.equals(previous.getReason(), logEntry.getReason())
                        && previous.getEndDate().plusDays(1).equals(logEntry.getMaintenanceDate())) {
                    periods.set(periods.size() - 1, new MaintenancePeriod(previous.getStartDate(),
                            logEntry.getMaintenanceDate(), slotId, slotName, timeRange, logEntry.getReason()));
                    continue;
                }
            }
            periods.add(new MaintenancePeriod(logEntry.getMaintenanceDate(), logEntry.getMaintenanceDate(),
                    slotId, slotName, timeRange, logEntry.getReason()));
        }
        periods.sort(Comparator.comparing(MaintenancePeriod::getStartDate).reversed());
        return periods;
    }

    @Transactional(readOnly = true)
    public List<FieldMaintenanceLog> getMaintenanceLogsByField(Long fieldId) {
        return maintenanceLogRepository.findByFieldIdOrderByMaintenanceDateDesc(fieldId);
    }

    @Transactional(readOnly = true)
    public List<FieldMaintenanceLog> getMaintenanceLogsByFieldAndDate(Long fieldId, LocalDate date) {
        return maintenanceLogRepository.findByFieldIdAndDate(fieldId, date);
    }

    private String storeFieldImage(MultipartFile file) {
        String originalFilename = StringUtils.cleanPath(
                file.getOriginalFilename() != null ? file.getOriginalFilename() : "field.jpg");
        String ext = StringUtils.getFilenameExtension(originalFilename);
        if (ext == null || !List.of("jpg", "jpeg", "png", "webp").contains(ext.toLowerCase())) {
            throw new IllegalArgumentException("Chỉ chấp nhận file ảnh định dạng JPG, JPEG, PNG hoặc WEBP!");
        }
        if (file.getSize() > 5L * 1024 * 1024) {
            throw new IllegalArgumentException("Mỗi ảnh sân bóng không được vượt quá 5MB.");
        }
        try {
            byte[] content = file.getBytes();
            String detectedType = detectImageType(content);
            String extensionType = ext.equalsIgnoreCase("jpg") || ext.equalsIgnoreCase("jpeg")
                    ? "jpeg" : ext.toLowerCase();
            if (!extensionType.equals(detectedType)
                    || file.getContentType() == null
                    || !file.getContentType().equalsIgnoreCase("image/" + detectedType)
                    && !(detectedType.equals("jpeg") && file.getContentType().equalsIgnoreCase("image/jpg"))) {
                throw new IllegalArgumentException("Định dạng thực tế của ảnh không khớp với tên hoặc MIME type.");
            }
            Path targetDir = Paths.get(uploadDir).toAbsolutePath().normalize();
            Files.createDirectories(targetDir);

            String newFileName = "field-" + UUID.randomUUID() + "." + ext.toLowerCase();
            Path targetFile = targetDir.resolve(newFileName).normalize();
            if (!targetFile.startsWith(targetDir)) {
                throw new SecurityException("Phát hiện đường dẫn file không an toàn (Path Traversal)!");
            }
            Files.write(targetFile, content);
            return "/images/fields/" + newFileName;
        } catch (IOException ex) {
            log.error("Lỗi khi lưu ảnh sân bóng: {}", ex.getMessage());
            throw new IllegalStateException("Không thể lưu file ảnh tải lên!");
        }
    }

    private String detectImageType(byte[] content) {
        if (content.length >= 3 && (content[0] & 0xFF) == 0xFF
                && (content[1] & 0xFF) == 0xD8 && (content[2] & 0xFF) == 0xFF) {
            return "jpeg";
        }
        if (content.length >= 8 && (content[0] & 0xFF) == 0x89 && content[1] == 0x50
                && content[2] == 0x4E && content[3] == 0x47
                && content[4] == 0x0D && content[5] == 0x0A
                && content[6] == 0x1A && content[7] == 0x0A) {
            return "png";
        }
        if (content.length >= 12 && content[0] == 'R' && content[1] == 'I'
                && content[2] == 'F' && content[3] == 'F'
                && content[8] == 'W' && content[9] == 'E'
                && content[10] == 'B' && content[11] == 'P') {
            return "webp";
        }
        throw new IllegalArgumentException("File tải lên không có chữ ký ảnh JPG, PNG hoặc WEBP hợp lệ.");
    }

    private List<MultipartFile> nonEmptyFiles(List<MultipartFile> files) {
        return files == null ? List.of() : files.stream().filter(file -> file != null && !file.isEmpty()).toList();
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private List<Booking> upcomingBookings(Long fieldId) {
        LocalDateTime now = LocalDateTime.now(VN_ZONE);
        return bookingRepository.findUpcomingBookingsForField(fieldId, now.toLocalDate(), now).stream()
                .filter(booking -> !LocalDateTime.of(booking.getBookingDate(),
                        booking.getEffectiveSlotStartTime()).isBefore(now))
                .toList();
    }
}
