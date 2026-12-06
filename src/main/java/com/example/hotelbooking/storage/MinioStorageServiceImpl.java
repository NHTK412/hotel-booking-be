package com.example.hotelbooking.storage;

import java.io.InputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.example.hotelbooking.config.MinioProperties;

import io.minio.BucketExistsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class MinioStorageServiceImpl implements StorageService {

    private static final Logger log = LoggerFactory.getLogger(MinioStorageServiceImpl.class);

    private final MinioClient minioClient;
    private final MinioProperties minioProperties;

    @Override
    public String upload(String bucket, String objectPath, InputStream inputStream, long size, String contentType) {
        try {
            ensureBucketExists(bucket);
            minioClient.putObject(
                    PutObjectArgs.builder()
                            .bucket(bucket)
                            .object(objectPath)
                            .stream(inputStream, size, -1)
                            .contentType(contentType)
                            .build());
            return bucket + "/" + objectPath;
        } catch (Exception e) {
            throw new IllegalStateException("Không thể tải tệp lên MinIO storage: " + e.getMessage(), e);
        }
    }

    @Override
    public void delete(String bucket, String objectPath) {
        if (bucket == null || bucket.isBlank() || objectPath == null || objectPath.isBlank()) {
            return;
        }
        String fullKey = bucket + "/" + objectPath;
        if (isDefaultAsset(fullKey)) {
            log.warn("Bỏ qua yêu cầu xóa ảnh mặc định hệ thống: {}", fullKey);
            return;
        }
        try {
            minioClient.removeObject(
                    RemoveObjectArgs.builder()
                            .bucket(bucket)
                            .object(objectPath)
                            .build());
        } catch (Exception e) {
            log.error("Không thể xóa object '{}' khỏi bucket '{}': {}", objectPath, bucket, e.getMessage());
        }
    }

    @Override
    public String resolvePublicUrl(String objectKeyOrUrl) {
        if (objectKeyOrUrl == null || objectKeyOrUrl.isBlank()) {
            return null;
        }
        String trimmed = objectKeyOrUrl.trim();
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed;
        }
        if ("avt.png".equalsIgnoreCase(trimmed)) {
            trimmed = DEFAULT_AVATAR_KEY;
        }
        String base = minioProperties.getPublicUrl();
        if (base == null || base.isBlank()) {
            return trimmed;
        }
        String normalizedBase = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
        String normalizedKey = trimmed.startsWith("/") ? trimmed.substring(1) : trimmed;
        return normalizedBase + "/" + normalizedKey;
    }

    @Override
    public String extractObjectKey(String objectKeyOrUrl) {
        if (objectKeyOrUrl == null || objectKeyOrUrl.isBlank()) {
            return null;
        }
        String trimmed = objectKeyOrUrl.trim();
        String base = minioProperties.getPublicUrl();
        if (base != null && !base.isBlank()) {
            String normalizedBase = base.endsWith("/") ? base : base + "/";
            if (trimmed.startsWith(normalizedBase)) {
                return trimmed.substring(normalizedBase.length());
            }
        }
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            int schemeIdx = trimmed.indexOf("://");
            int firstSlash = trimmed.indexOf('/', schemeIdx + 3);
            if (firstSlash > 0 && firstSlash + 1 < trimmed.length()) {
                return trimmed.substring(firstSlash + 1);
            }
        }
        return trimmed.startsWith("/") ? trimmed.substring(1) : trimmed;
    }

    @Override
    public boolean isDefaultAsset(String objectKeyOrUrl) {
        if (objectKeyOrUrl == null || objectKeyOrUrl.isBlank()) {
            return true;
        }
        String lower = objectKeyOrUrl.trim().toLowerCase();
        return lower.equals("avt.png")
                || lower.contains("/defaults/")
                || lower.endsWith("default-avatar.png");
    }

    private void ensureBucketExists(String bucket) throws Exception {
        boolean exists = minioClient.bucketExists(BucketExistsArgs.builder().bucket(bucket).build());
        if (!exists) {
            minioClient.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
        }
    }
}
