package com.example.hotelbooking.service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.example.hotelbooking.config.MinioProperties;
import com.example.hotelbooking.dto.fileupload.FileUploadResponseDTO;
import com.example.hotelbooking.enums.MediaAssetStatusEnum;
import com.example.hotelbooking.exception.BadRequestException;
import com.example.hotelbooking.model.MediaAsset;
import com.example.hotelbooking.repository.MediaAssetRepository;
import com.example.hotelbooking.storage.FileValidationUtil;
import com.example.hotelbooking.storage.StorageService;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

@Service
@RequiredArgsConstructor
public class FileUploadService {

    private static final Logger logger = LoggerFactory.getLogger(FileUploadService.class);
    private static final DateTimeFormatter PATH_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy/MM");

    private final StorageService storageService;
    private final MinioProperties minioProperties;
    private final MediaAssetRepository mediaAssetRepository;

    @Transactional
    public FileUploadResponseDTO uploadImage(MultipartFile file, String category, Long uploadedBy) throws IOException {
        FileValidationUtil.ValidatedImage validated = FileValidationUtil.validateImage(file);

        String normalizedCategory = normalizeCategory(category);
        String bucket = resolveBucket(normalizedCategory);
        String dateSegment = LocalDate.now().format(PATH_DATE_FORMAT);
        String objectPath = normalizedCategory + "/" + dateSegment + "/" + UUID.randomUUID() + "." + validated.extension();

        String objectKey = storageService.upload(
                bucket,
                objectPath,
                new ByteArrayInputStream(validated.bytes()),
                validated.bytes().length,
                validated.contentType());

        MediaAsset asset = MediaAsset.builder()
                .bucket(bucket)
                .objectKey(objectKey)
                .contentType(validated.contentType())
                .fileSize((long) validated.bytes().length)
                .status(MediaAssetStatusEnum.TEMPORARY)
                .uploadedBy(uploadedBy)
                .build();
        mediaAssetRepository.save(asset);

        String publicUrl = storageService.resolvePublicUrl(objectKey);

        return FileUploadResponseDTO.builder()
                .fileName(objectKey)
                .filePath(publicUrl)
                .objectKey(objectKey)
                .url(publicUrl)
                .contentType(validated.contentType())
                .size((long) validated.bytes().length)
                .build();
    }

    @Transactional
    public List<FileUploadResponseDTO> uploadMultipleImages(
            List<MultipartFile> files, String category, Long uploadedBy) throws IOException {
        if (files == null || files.isEmpty()) {
            throw new BadRequestException("INVALID_FILE_FORMAT", "Danh sách tệp tải lên không được để trống.");
        }
        if (files.size() > FileValidationUtil.MAX_ROOM_TYPE_PREVIEW_IMAGES) {
            throw new BadRequestException("INVALID_FILE_FORMAT",
                    "Chỉ được tải lên tối đa " + FileValidationUtil.MAX_ROOM_TYPE_PREVIEW_IMAGES + " ảnh mỗi lần.");
        }

        List<FileUploadResponseDTO> results = new ArrayList<>(files.size());
        for (MultipartFile file : files) {
            results.add(uploadImage(file, category, uploadedBy));
        }
        return results;
    }

    @Transactional
    public void markAttached(String objectKeyOrUrl, String entityType, Long entityId) {
        if (objectKeyOrUrl == null || objectKeyOrUrl.isBlank()) {
            return;
        }
        String key = storageService.extractObjectKey(objectKeyOrUrl);
        if (key == null || storageService.isDefaultAsset(key)) {
            return;
        }
        mediaAssetRepository.findByObjectKey(key).ifPresent(asset -> {
            asset.setStatus(MediaAssetStatusEnum.ATTACHED);
            asset.setEntityType(entityType);
            asset.setEntityId(entityId);
            mediaAssetRepository.save(asset);
        });
    }

    @Transactional
    public void markPendingDelete(String objectKeyOrUrl) {
        if (objectKeyOrUrl == null || objectKeyOrUrl.isBlank()) {
            return;
        }
        String key = storageService.extractObjectKey(objectKeyOrUrl);
        if (key == null || storageService.isDefaultAsset(key)) {
            return;
        }
        mediaAssetRepository.findByObjectKey(key).ifPresent(asset -> {
            asset.setStatus(MediaAssetStatusEnum.PENDING_DELETE);
            mediaAssetRepository.save(asset);
        });
    }

    public String resolvePublicUrl(String objectKeyOrUrl) {
        return storageService.resolvePublicUrl(objectKeyOrUrl);
    }

    public String extractObjectKey(String objectKeyOrUrl) {
        return storageService.extractObjectKey(objectKeyOrUrl);
    }

    // Backwards-compatible aliases used by existing services & mocks
    @Transactional
    public boolean deleteFile(String fileUrl) {
        markAttached(fileUrl, null, null);
        return true;
    }

    @Transactional
    public boolean deleteFileByPublicId(String fileUrl) {
        markPendingDelete(fileUrl);
        return true;
    }

    /**
     * Orphan Media Cleanup Job: chỉ dọn dẹp các ảnh TEMPORARY hoặc PENDING_DELETE
     * quá 24 giờ VÀ đã kiểm tra không còn bất kỳ bản ghi nào trong DB tham chiếu tới.
     */
    @Scheduled(fixedDelay = 3600000)
    @SchedulerLock(name = "cleanupOrphanMediaAssets", lockAtMostFor = "15m", lockAtLeastFor = "1m")
    @Transactional
    public void cleanupOrphanMediaAssets() {
        LocalDateTime threshold = LocalDateTime.now().minusHours(24);
        List<MediaAsset> candidates = new ArrayList<>();
        candidates.addAll(mediaAssetRepository.findByStatusAndCreatedAtBefore(MediaAssetStatusEnum.TEMPORARY, threshold));
        candidates.addAll(mediaAssetRepository.findByStatusAndUpdatedAtBefore(MediaAssetStatusEnum.PENDING_DELETE, threshold));

        for (MediaAsset asset : candidates) {
            try {
                if (storageService.isDefaultAsset(asset.getObjectKey())) {
                    continue;
                }
                long refs = mediaAssetRepository.countActiveReferences(asset.getObjectKey());
                if (refs > 0) {
                    asset.setStatus(MediaAssetStatusEnum.ATTACHED);
                    mediaAssetRepository.save(asset);
                    continue;
                }
                String objectPath = stripBucketPrefix(asset.getBucket(), asset.getObjectKey());
                storageService.delete(asset.getBucket(), objectPath);
                mediaAssetRepository.delete(asset);
            } catch (Exception e) {
                logger.error("Không thể dọn dẹp media asset {}: {}", asset.getObjectKey(), e.getMessage());
            }
        }
    }

    private String normalizeCategory(String category) {
        if (category == null || category.isBlank()) {
            return "public";
        }
        String lower = category.trim().toLowerCase(Locale.ROOT);
        if (lower.equals("avatar") || lower.equals("avatars") || lower.equals("user")) {
            return "avatars";
        }
        if (lower.equals("accommodation") || lower.equals("accommodations") || lower.equals("room") || lower.equals("room-type")) {
            return "accommodations";
        }
        return "public";
    }

    private String resolveBucket(String normalizedCategory) {
        return switch (normalizedCategory) {
            case "avatars" -> minioProperties.getBucket().getAvatars();
            case "accommodations" -> minioProperties.getBucket().getAccommodations();
            default -> minioProperties.getBucket().getPublic();
        };
    }

    private String stripBucketPrefix(String bucket, String objectKey) {
        String prefix = bucket + "/";
        return objectKey.startsWith(prefix) ? objectKey.substring(prefix.length()) : objectKey;
    }
}
