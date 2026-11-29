package com.example.football.service;

import com.example.football.entity.FieldMaintenanceLog;
import com.example.football.entity.FootballField;
import com.example.football.entity.Booking;
import com.example.football.entity.User;
import com.example.football.enums.BookingStatus;
import com.example.football.enums.FieldType;
import com.example.football.enums.FieldStatus;
import com.example.football.enums.PaymentStatus;
import com.example.football.form.FieldForm;
import com.example.football.repository.BookingRepository;
import com.example.football.repository.BookingStatusHistoryRepository;
import com.example.football.repository.FieldMaintenanceLogRepository;
import com.example.football.repository.FootballFieldRepository;
import com.example.football.repository.TimeSlotRepository;
import com.example.football.repository.UserRepository;
import com.example.football.repository.FieldPriceHistoryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FootballFieldServiceTest {

    @Mock
    private FootballFieldRepository fieldRepository;
    @Mock
    private FieldMaintenanceLogRepository maintenanceLogRepository;
    @Mock
    private TimeSlotRepository timeSlotRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private BookingRepository bookingRepository;
    @Mock
    private BookingStatusHistoryRepository bookingStatusHistoryRepository;
    @Mock
    private PromotionService promotionService;
    @Mock
    private FieldPriceHistoryRepository priceHistoryRepository;
    @Mock
    private PasswordEncoder passwordEncoder;

    @InjectMocks
    private FootballFieldService fieldService;

    @Test
    void rejectsDuplicateFieldNameBeforeSaving() {
        when(fieldRepository.existsByFieldCode("SAN-5-B")).thenReturn(false);
        when(fieldRepository.existsByNameIgnoreCase("Sân A")).thenReturn(true);
        when(userRepository.findByUsername("owner")).thenReturn(Optional.of(
                User.builder().username("owner").build()));
        FieldForm form = newFieldForm(List.of(validJpeg()));
        form.setName("Sân A");

        assertThrows(IllegalArgumentException.class, () -> fieldService.saveOrUpdateField(form, "owner"));

        verify(fieldRepository, never()).save(any(FootballField.class));
    }

    @Test
    void rejectsImageWhoseBytesDoNotMatchImageExtensionAndMimeType() {
        when(fieldRepository.existsByFieldCode("SAN-5-B")).thenReturn(false);
        when(fieldRepository.existsByNameIgnoreCase("Sân mới")).thenReturn(false);
        when(userRepository.findByUsername("owner")).thenReturn(Optional.of(
                User.builder().username("owner").build()));

        MockMultipartFile fakeImage = new MockMultipartFile(
                "imageFiles", "photo.jpg", "image/jpeg", "not an image".getBytes());
        assertThrows(IllegalArgumentException.class, () -> fieldService.saveOrUpdateField(
                newFieldForm(List.of(fakeImage)), "owner"));

        verify(fieldRepository, never()).save(any(FootballField.class));
    }

    @Test
    void rejectsMaintenanceBlockInPast() {
        LocalDate yesterday = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).minusDays(1);

        assertThrows(IllegalArgumentException.class, () -> fieldService.createMaintenanceSchedule(
                1L, yesterday, yesterday, null, "Bảo dưỡng", "owner"));

        verify(fieldRepository, never()).findByIdWithLock(anyLong());
    }

    @Test
    void rejectsDuplicateFullDayMaintenanceBlock() {
        LocalDate date = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(1);
        when(fieldRepository.findByIdWithLock(1L)).thenReturn(Optional.of(FootballField.builder().id(1L).build()));
        when(bookingRepository.findUpcomingBookingsForField(anyLong(), any(), any())).thenReturn(List.of());
        when(maintenanceLogRepository.findByFieldIdAndDateRange(1L, date, date)).thenReturn(List.of(
                FieldMaintenanceLog.builder().maintenanceDate(date).build()));

        assertThrows(IllegalArgumentException.class, () -> fieldService.createMaintenanceSchedule(
                1L, date, date, null, "Bảo dưỡng", "owner"));

        verify(maintenanceLogRepository, never()).save(any(FieldMaintenanceLog.class));
    }

    @Test
    void rejectsChangingFieldTypeWhileValidFutureBookingsExist() {
        FootballField field = FootballField.builder()
                .id(1L)
                .name("Sân A")
                .fieldCode("SAN-5-A")
                .fieldType(FieldType.SAN_5)
                .build();
        when(fieldRepository.findByIdWithLock(1L)).thenReturn(Optional.of(field));
        when(userRepository.findByUsername("owner")).thenReturn(Optional.of(
                User.builder().username("owner").build()));
        when(fieldRepository.existsByNameIgnoreCaseAndIdNot("Sân A", 1L)).thenReturn(false);
        when(bookingRepository.existsValidFutureBookingForField(anyLong(), any(), any(), any())).thenReturn(true);
        FieldForm form = FieldForm.builder()
                .id(1L)
                .fieldCode("OTHER-CODE")
                .name("Sân A")
                .fieldType(FieldType.SAN_7)
                .basePricePerSlot(new BigDecimal("200000"))
                .weekendPricePerSlot(new BigDecimal("200000"))
                .holidayPricePerSlot(new BigDecimal("200000"))
                .build();

        assertThrows(IllegalStateException.class, () -> fieldService.saveOrUpdateField(form, "owner"));

        verify(fieldRepository, never()).save(any(FootballField.class));
    }

    @Test
    void priceChangesRequirePasswordAndRecordOldAndNewPrices() {
        FootballField field = FootballField.builder().id(1L).name("Sân A").fieldCode("SAN-5-A")
                .fieldType(FieldType.SAN_5)
                .basePricePerSlot(new BigDecimal("200000"))
                .weekendPricePerSlot(new BigDecimal("250000"))
                .holidayPricePerSlot(new BigDecimal("300000"))
                .imageUrl("/images/field.jpg").build();
        User owner = User.builder().id(9L).username("owner").password("encoded").build();
        when(userRepository.findByUsername("owner")).thenReturn(Optional.of(owner));
        when(fieldRepository.findByIdWithLock(1L)).thenReturn(Optional.of(field));
        when(fieldRepository.existsByNameIgnoreCaseAndIdNot("Sân A", 1L)).thenReturn(false);
        when(passwordEncoder.matches("current", "encoded")).thenReturn(true);
        when(fieldRepository.save(any(FootballField.class))).thenAnswer(invocation -> invocation.getArgument(0));

        FieldForm form = FieldForm.builder().id(1L).fieldCode("IGNORED")
                .name("Sân A").fieldType(FieldType.SAN_5)
                .basePricePerSlot(new BigDecimal("210000"))
                .weekendPricePerSlot(new BigDecimal("260000"))
                .holidayPricePerSlot(new BigDecimal("310000"))
                .currentPassword("current").build();

        fieldService.saveOrUpdateField(form, "owner");

        ArgumentCaptor<com.example.football.entity.FieldPriceHistory> historyCaptor =
                ArgumentCaptor.forClass(com.example.football.entity.FieldPriceHistory.class);
        verify(priceHistoryRepository).save(historyCaptor.capture());
        assertEquals(new BigDecimal("200000"), historyCaptor.getValue().getWeekdayPrice());
        assertEquals(new BigDecimal("260000"), historyCaptor.getValue().getNewWeekendPrice());
        assertEquals(new BigDecimal("310000"), field.getHolidayPricePerSlot());
    }

    @Test
    void rejectsPriceChangesWhenPasswordIsIncorrect() {
        FootballField field = FootballField.builder().id(1L).name("Sân A").fieldCode("SAN-5-A")
                .fieldType(FieldType.SAN_5)
                .basePricePerSlot(new BigDecimal("200000"))
                .weekendPricePerSlot(new BigDecimal("200000"))
                .holidayPricePerSlot(new BigDecimal("200000")).build();
        when(userRepository.findByUsername("owner")).thenReturn(Optional.of(
                User.builder().username("owner").password("encoded").build()));
        when(fieldRepository.findByIdWithLock(1L)).thenReturn(Optional.of(field));
        when(fieldRepository.existsByNameIgnoreCaseAndIdNot("Sân A", 1L)).thenReturn(false);
        when(passwordEncoder.matches("wrong", "encoded")).thenReturn(false);

        FieldForm form = FieldForm.builder().id(1L).name("Sân A").fieldType(FieldType.SAN_5)
                .basePricePerSlot(new BigDecimal("220000"))
                .weekendPricePerSlot(new BigDecimal("200000"))
                .holidayPricePerSlot(new BigDecimal("200000")).currentPassword("wrong").build();

        assertThrows(IllegalArgumentException.class, () -> fieldService.saveOrUpdateField(form, "owner"));
        verify(priceHistoryRepository, never()).save(any());
        verify(fieldRepository, never()).save(any(FootballField.class));
    }

    @Test
    void deactivatingFieldCancelsUnpaidHoldsButKeepsPaidBookings() {
        FootballField field = FootballField.builder().id(1L).status(FieldStatus.ACTIVE).build();
        User owner = User.builder().id(9L).username("owner").build();
        Booking pending = Booking.builder().id(2L).status(BookingStatus.PENDING_PAYMENT)
                .paymentStatus(PaymentStatus.UNPAID).build();
        Booking confirmed = Booking.builder().id(3L).status(BookingStatus.CONFIRMED)
                .paymentStatus(PaymentStatus.PAID).build();
        when(fieldRepository.findByIdWithLock(1L)).thenReturn(Optional.of(field));
        when(userRepository.findByUsername("owner")).thenReturn(Optional.of(owner));
        when(bookingRepository.findUpcomingBookingsForField(anyLong(), any(), any()))
                .thenReturn(List.of(pending, confirmed));

        fieldService.changeFieldStatus(1L, FieldStatus.INACTIVE, "owner");

        org.junit.jupiter.api.Assertions.assertEquals(BookingStatus.CANCELLED_NO_REFUND, pending.getStatus());
        org.junit.jupiter.api.Assertions.assertEquals(BookingStatus.CONFIRMED, confirmed.getStatus());
        verify(promotionService).releaseReservation(2L);
    }

    private FieldForm newFieldForm(List<org.springframework.web.multipart.MultipartFile> images) {
        return FieldForm.builder()
                .fieldCode("SAN-5-B")
                .name("Sân mới")
                .fieldType(FieldType.SAN_5)
                .basePricePerSlot(new BigDecimal("200000"))
                .imageFiles(images)
                .build();
    }

    private MockMultipartFile validJpeg() {
        return new MockMultipartFile("imageFiles", "photo.jpg", "image/jpeg",
                new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF});
    }
}
