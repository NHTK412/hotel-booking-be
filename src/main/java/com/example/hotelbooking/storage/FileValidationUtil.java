package com.example.hotelbooking.storage;

import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.web.multipart.MultipartFile;

import com.example.hotelbooking.exception.BadRequestException;

/**
 * Kiểm duyệt chặt chẽ tệp ảnh tải lên: dung lượng (<= 5MB), extension, MIME type và Magic Bytes.
 */
public final class FileValidationUtil {

    public static final long MAX_FILE_SIZE_BYTES = 5L * 1024 * 1024; // 5 MB
    public static final int MAX_ROOM_TYPE_PREVIEW_IMAGES = 8;

    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("jpg", "jpeg", "png", "webp");
    private static final Map<String, String> EXTENSION_TO_MIME = Map.of(
            "jpg", "image/jpeg",
            "jpeg", "image/jpeg",
            "png", "image/png",
            "webp", "image/webp"
    );

    private FileValidationUtil() {
    }

    public record ValidatedImage(String extension, String contentType, byte[] bytes) {
    }

    public static ValidatedImage validateImage(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("INVALID_FILE_FORMAT", "Tệp tải lên không được để trống.");
        }
        if (file.getSize() > MAX_FILE_SIZE_BYTES) {
            throw new BadRequestException("INVALID_FILE_FORMAT", "Kích thước tệp vượt quá giới hạn 5 MB.");
        }

        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null || originalFilename.isBlank()
                || originalFilename.contains("..")
                || originalFilename.contains("/")
                || originalFilename.contains("\\")) {
            throw new BadRequestException("INVALID_FILE_FORMAT", "Tên tệp không hợp lệ hoặc chứa ký tự cấm.");
        }

        String extension = extractExtension(originalFilename);
        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new BadRequestException("INVALID_FILE_FORMAT",
                    "Định dạng tệp không được hỗ trợ. Chỉ chấp nhận JPG, PNG, WebP.");
        }

        String declaredContentType = file.getContentType();
        if (declaredContentType == null || !EXTENSION_TO_MIME.containsValue(declaredContentType.toLowerCase(Locale.ROOT))) {
            throw new BadRequestException("INVALID_FILE_FORMAT",
                    "Content-Type không hợp lệ. Chỉ chấp nhận image/jpeg, image/png, image/webp.");
        }

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new BadRequestException("INVALID_FILE_FORMAT", "Không thể đọc nội dung tệp tải lên.");
        }

        String detectedMime = detectMimeByMagicBytes(bytes);
        if (detectedMime == null) {
            throw new BadRequestException("INVALID_FILE_FORMAT",
                    "Nội dung tệp (Magic Bytes) không khớp định dạng ảnh hợp lệ (JPG, PNG, WebP).");
        }

        String expectedMime = EXTENSION_TO_MIME.get(extension);
        if (!expectedMime.equals(detectedMime)) {
            throw new BadRequestException("INVALID_FILE_FORMAT",
                    "Phần mở rộng tệp không khớp với nội dung ảnh thực tế.");
        }

        return new ValidatedImage(extension, detectedMime, bytes);
    }

    private static String extractExtension(String filename) {
        int dotIdx = filename.lastIndexOf('.');
        if (dotIdx < 0 || dotIdx == filename.length() - 1) {
            return "";
        }
        return filename.substring(dotIdx + 1).toLowerCase(Locale.ROOT);
    }

    private static String detectMimeByMagicBytes(byte[] data) {
        if (data == null || data.length < 12) {
            return null;
        }
        // JPEG: FF D8 FF
        if ((data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8 && (data[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if ((data[0] & 0xFF) == 0x89 && data[1] == 0x50 && data[2] == 0x4E && data[3] == 0x47
                && data[4] == 0x0D && data[5] == 0x0A && data[6] == 0x1A && data[7] == 0x0A) {
            return "image/png";
        }
        // WebP: RIFF....WEBP
        if (data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F'
                && data[8] == 'W' && data[9] == 'E' && data[10] == 'B' && data[11] == 'P') {
            return "image/webp";
        }
        return null;
    }
}
