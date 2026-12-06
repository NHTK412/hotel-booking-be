package com.example.hotelbooking.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import com.example.hotelbooking.dto.common.PagedResponse;
import com.example.hotelbooking.dto.roomtype.RoomTypeRequestDTO;
import com.example.hotelbooking.exception.BadRequestException;
import com.example.hotelbooking.model.Accommodation;
import com.example.hotelbooking.model.RoomType;
import com.example.hotelbooking.repository.AccommodationRepository;
import com.example.hotelbooking.repository.LocationRepository;
import com.example.hotelbooking.repository.RoomTypeRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.repository.UserRepository;
import com.example.hotelbooking.util.PaginationUtil;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests for BigDecimal/Discount Validation, PagedResponse (Max 50) & Query Optimization (HBV2-19)")
class PricePaginationAndQueryOptimizationTest {

    @Mock
    private AccommodationRepository accommodationRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private LocationRepository locationRepository;
    @Mock
    private UserAuthProviderRepository userAuthProviderRepository;
    @Mock
    private FileUploadService fileUploadService;
    @Mock
    private RoomTypeRepository roomTypeRepository;

    private AccommodationService accommodationService;
    private RoomTypeService roomTypeService;
    private Validator validator;

    @BeforeEach
    void setUp() {
        accommodationService = new AccommodationService(
                accommodationRepository, userRepository, locationRepository, userAuthProviderRepository, fileUploadService);
        roomTypeService = new RoomTypeService(
                roomTypeRepository, userAuthProviderRepository, accommodationRepository, fileUploadService);
        validator = Validation.buildDefaultValidatorFactory().getValidator();
    }

    @Test
    @DisplayName("Validation discountPercent (0-100%): DTO & patchRoomType chặn giá trị < 0 hoặc > 100")
    void discountPercent_blocksOutOfRangeValues() {
        RoomTypeRequestDTO invalidDto = RoomTypeRequestDTO.builder()
                .name("Suite")
                .price(1000000.0)
                .discount(150.0)
                .accommodationId(1L)
                .capacity(2)
                .bedroom(1)
                .build();
        Set<ConstraintViolation<RoomTypeRequestDTO>> violations = validator.validate(invalidDto);
        assertFalse(violations.isEmpty());
        assertTrue(violations.stream().anyMatch(v -> v.getPropertyPath().toString().equals("discount")));

        BadRequestException over100 = assertThrows(BadRequestException.class,
                () -> roomTypeService.patchRoomType("host@test.com", 1L, 1000000.0, 120.0));
        assertEquals("VALIDATION_ERROR", over100.getErrorCode());

        BadRequestException negative = assertThrows(BadRequestException.class,
                () -> roomTypeService.patchRoomType("host@test.com", 1L, 1000000.0, -5.0));
        assertEquals("VALIDATION_ERROR", negative.getErrorCode());
    }

    @Test
    @DisplayName("PaginationUtil & PagedResponse: size=10000 bị giới hạn ở 50, page âm đưa về 0")
    void pagination_clampsPageAndSizeToMax50() {
        Pageable pageable = PaginationUtil.of(-3, 10000);
        assertEquals(0, pageable.getPageNumber());
        assertEquals(50, pageable.getPageSize());

        PagedResponse<String> paged = PagedResponse.of(List.of("A", "B"), 0, 50, 120);
        assertEquals(0, paged.getPage());
        assertEquals(50, paged.getSize());
        assertEquals(3, paged.getTotalPages());
        assertTrue(paged.isHasNext());
    }

    @Test
    @DisplayName("GeoHash Nearby: Quét đủ 9 ô (center + 8 ô hàng xóm) thay vì 1 ô đơn lẻ")
    @SuppressWarnings("unchecked")
    void findNearbyAccommodations_queries9GeoHashCells() {
        when(accommodationRepository.findNearbyInPrefixes(any(), eq(5))).thenReturn(List.of());

        accommodationService.findNearbyAccommodations(10.7769, 106.7009, 5, null);

        ArgumentCaptor<List<String>> prefixesCaptor = ArgumentCaptor.forClass(List.class);
        verify(accommodationRepository).findNearbyInPrefixes(prefixesCaptor.capture(), eq(5));
        assertEquals(9, prefixesCaptor.getValue().size());
    }

    @Test
    @DisplayName("RoomType Search: Truyền locationId = null vẫn tìm kiếm bình thường trên toàn quốc")
    void searchRoomTypes_withNullLocationId_returnsAvailableRooms() {
        Accommodation acc = new Accommodation();
        acc.setAccommodationId(1L);
        acc.setAccommodationName("Hotel");
        acc.setAddress("Addr");

        RoomType rt = new RoomType();
        rt.setRoomtypeId(10L);
        rt.setName("Deluxe");
        rt.setPrice(1000000.0);
        rt.setDiscount(10.0);
        rt.setAccommodation(acc);

        Pageable pageable = PaginationUtil.of(0, 10);
        when(roomTypeRepository.findAvailableRoomTypes(eq(null), eq(2), eq(1), any(), any(), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of(rt)));

        var results = roomTypeService.getAllRoomTypes(null, null, null, 2, 1, pageable);
        assertEquals(1, results.size());
        assertEquals("Deluxe", results.get(0).getName());
    }
}
