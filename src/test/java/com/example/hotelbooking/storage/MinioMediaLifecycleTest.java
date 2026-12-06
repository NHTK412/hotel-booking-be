package com.example.hotelbooking.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import com.example.hotelbooking.config.MinioProperties;
import com.example.hotelbooking.enums.MediaAssetStatusEnum;
import com.example.hotelbooking.exception.BadRequestException;
import com.example.hotelbooking.model.MediaAsset;
import com.example.hotelbooking.repository.MediaAssetRepository;
import com.example.hotelbooking.service.FileUploadService;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests for MinIO Storage, Magic-Bytes Validation & Orphan Media Cleanup (HBV2-13)")
class MinioMediaLifecycleTest {

    @Mock
    private StorageService storageService;

    @Mock
    private MediaAssetRepository mediaAssetRepository;

    private MinioProperties minioProperties;
    private FileUploadService fileUploadService;

    private static final byte[] VALID_PNG_BYTES = new byte[] {
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52
    };

    private static final byte[] VALID_JPEG_BYTES = new byte[] {
            (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0,
            0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01
    };

    @BeforeEach
    void setUp() {
        minioProperties = new MinioProperties();
        minioProperties.setPublicUrl("http://localhost:9000");
        fileUploadService = new FileUploadService(storageService, minioProperties, mediaAssetRepository);
    }

    @Test
    @DisplayName("FileValidationUtil: Chấp nhận ảnh PNG/JPEG hợp lệ và chặn SVG/EXE/giả mạo Magic Bytes/Path Traversal/>5MB")
    void fileValidation_enforcesMagicBytesAndLimits() {
        MockMultipartFile validPng = new MockMultipartFile("file", "hotel.png", "image/png", VALID_PNG_BYTES);
        var validated = FileValidationUtil.validateImage(validPng);
        assertEquals("png", validated.extension());
        assertEquals("image/png", validated.contentType());

        // Chặn SVG
        MockMultipartFile svgFile = new MockMultipartFile("file", "xss.svg", "image/svg+xml", "<svg></svg>".getBytes());
        BadRequestException svgEx = assertThrows(BadRequestException.class, () -> FileValidationUtil.validateImage(svgFile));
        assertEquals("INVALID_FILE_FORMAT", svgEx.getErrorCode());

        // Chặn EXE đội lốt .png (Magic Bytes không khớp)
        byte[] fakeExeBytes = "MZ\u0090\u0000\u0003\u0000\u0000\u0000\u0004\u0000\u0000\u0000".getBytes();
        MockMultipartFile spoofedPng = new MockMultipartFile("file", "virus.png", "image/png", fakeExeBytes);
        BadRequestException spoofEx = assertThrows(BadRequestException.class, () -> FileValidationUtil.validateImage(spoofedPng));
        assertEquals("INVALID_FILE_FORMAT", spoofEx.getErrorCode());

        // Chặn Path Traversal
        MockMultipartFile traversalFile = new MockMultipartFile("file", "../secret.png", "image/png", VALID_PNG_BYTES);
        assertThrows(BadRequestException.class, () -> FileValidationUtil.validateImage(traversalFile));

        // Chặn file vượt 5MB
        byte[] oversized = new byte[(int) FileValidationUtil.MAX_FILE_SIZE_BYTES + 10];
        System.arraycopy(VALID_JPEG_BYTES, 0, oversized, 0, VALID_JPEG_BYTES.length);
        MockMultipartFile bigFile = new MockMultipartFile("file", "huge.jpg", "image/jpeg", oversized);
        assertThrows(BadRequestException.class, () -> FileValidationUtil.validateImage(bigFile));
    }

    @Test
    @DisplayName("Upload nhiều ảnh: Chặn khi vượt quá giới hạn 8 ảnh (MAX_ROOM_TYPE_PREVIEW_IMAGES)")
    void uploadMultiple_blocksMoreThan8Files() {
        List<org.springframework.web.multipart.MultipartFile> nineFiles = java.util.stream.IntStream.range(0, 9)
                .mapToObj(i -> (org.springframework.web.multipart.MultipartFile) new MockMultipartFile(
                        "files", "img" + i + ".png", "image/png", VALID_PNG_BYTES))
                .toList();

        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> fileUploadService.uploadMultipleImages(nineFiles, "accommodations", 1L));
        assertEquals("INVALID_FILE_FORMAT", ex.getErrorCode());
    }

    @Test
    @DisplayName("OrphanMediaCleanupJob: Không bao giờ xóa ảnh mặc định hoặc ảnh còn tham chiếu trong DB, chỉ xóa ảnh mồ côi thật sự")
    void cleanupOrphanMediaAssets_preservesReferencedAndDefaultAssets() {
        MediaAsset defaultAsset = MediaAsset.builder()
                .id(1L).bucket("hotel-avatars")
                .objectKey("hotel-avatars/defaults/default-avatar.png")
                .status(MediaAssetStatusEnum.TEMPORARY)
                .createdAt(LocalDateTime.now().minusDays(2))
                .build();

        MediaAsset referencedCover = MediaAsset.builder()
                .id(2L).bucket("hotel-accommodations")
                .objectKey("hotel-accommodations/accommodations/2026/12/cover.png")
                .status(MediaAssetStatusEnum.TEMPORARY)
                .createdAt(LocalDateTime.now().minusDays(2))
                .build();

        MediaAsset trueOrphan = MediaAsset.builder()
                .id(3L).bucket("hotel-accommodations")
                .objectKey("hotel-accommodations/accommodations/2026/12/orphan.png")
                .status(MediaAssetStatusEnum.PENDING_DELETE)
                .updatedAt(LocalDateTime.now().minusDays(2))
                .build();

        when(mediaAssetRepository.findByStatusAndCreatedAtBefore(eq(MediaAssetStatusEnum.TEMPORARY), any()))
                .thenReturn(List.of(defaultAsset, referencedCover));
        when(mediaAssetRepository.findByStatusAndUpdatedAtBefore(eq(MediaAssetStatusEnum.PENDING_DELETE), any()))
                .thenReturn(List.of(trueOrphan));

        when(storageService.isDefaultAsset(defaultAsset.getObjectKey())).thenReturn(true);
        when(storageService.isDefaultAsset(referencedCover.getObjectKey())).thenReturn(false);
        when(storageService.isDefaultAsset(trueOrphan.getObjectKey())).thenReturn(false);

        when(mediaAssetRepository.countActiveReferences(referencedCover.getObjectKey())).thenReturn(1L);
        when(mediaAssetRepository.countActiveReferences(trueOrphan.getObjectKey())).thenReturn(0L);

        fileUploadService.cleanupOrphanMediaAssets();

        // Ảnh mặc định & ảnh bìa đang dùng KHÔNG bị xóa khỏi MinIO
        verify(storageService, never()).delete(eq("hotel-avatars"), any());
        verify(storageService, never()).delete(eq("hotel-accommodations"), eq("accommodations/2026/12/cover.png"));
        assertEquals(MediaAssetStatusEnum.ATTACHED, referencedCover.getStatus());

        // Ảnh mồ côi thật sự bị xóa sạch khỏi MinIO & DB
        verify(storageService).delete("hotel-accommodations", "accommodations/2026/12/orphan.png");
        verify(mediaAssetRepository).delete(trueOrphan);
    }

    @Test
    @DisplayName("MinioStorageServiceImpl: Tự động resolve public URL và nhận diện chính xác default asset")
    void minioStorageService_resolvesPublicUrlAndProtectsDefaults() {
        MinioStorageServiceImpl impl = new MinioStorageServiceImpl(null, minioProperties);
        assertEquals("http://localhost:9000/hotel-avatars/defaults/default-avatar.png",
                impl.resolvePublicUrl("avt.png"));
        assertEquals("http://localhost:9000/hotel-accommodations/a/b.png",
                impl.resolvePublicUrl("hotel-accommodations/a/b.png"));
        assertTrue(impl.isDefaultAsset("hotel-avatars/defaults/default-avatar.png"));
        assertFalse(impl.isDefaultAsset("hotel-avatars/avatars/2026/12/custom.png"));
    }
}
