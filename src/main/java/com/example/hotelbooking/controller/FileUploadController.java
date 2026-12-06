package com.example.hotelbooking.controller;

import java.io.IOException;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.example.hotelbooking.dto.fileupload.FileUploadResponseDTO;
import com.example.hotelbooking.security.CustomUserDetails;
import com.example.hotelbooking.service.FileUploadService;
import com.example.hotelbooking.util.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "9. Tải Tệp & Hình Ảnh (MinIO Object Storage)", description = "Các API tải ảnh đơn lẻ hoặc hàng loạt lên MinIO S3-Compatible Storage có kiểm duyệt Magic Bytes & MIME")
@RestController
public class FileUploadController {

    private final FileUploadService fileUploadService;

    public FileUploadController(FileUploadService fileUploadService) {
        this.fileUploadService = fileUploadService;
    }

    @Operation(summary = "Tải một ảnh lên MinIO Storage", description = "Kiểm duyệt dung lượng (<= 5MB), extension, MIME & Magic Bytes (JPG/PNG/WebP), trả về 201 Created kèm objectKey & URL")
    @PostMapping(value = {"/files/upload", "/file-upload/cdn"}, consumes = "multipart/form-data")
    public ResponseEntity<ApiResponse<FileUploadResponseDTO>> uploadSingle(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "category", required = false, defaultValue = "accommodations") String category)
            throws IOException {
        Long userId = userDetails != null ? userDetails.getUserId() : null;
        FileUploadResponseDTO dto = fileUploadService.uploadImage(file, category, userId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>(true, "Tải ảnh lên MinIO thành công", dto));
    }

    @Operation(summary = "Tải nhiều ảnh cùng lúc lên MinIO Storage (Tối đa 8 ảnh)", description = "Kiểm duyệt từng tệp ảnh và trả về 201 Created kèm danh sách objectKey & URL")
    @PostMapping(value = {"/files/upload/multiple", "/file-upload/cdn/multiple"}, consumes = "multipart/form-data")
    public ResponseEntity<ApiResponse<List<FileUploadResponseDTO>>> uploadMultiple(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam("files") List<MultipartFile> files,
            @RequestParam(value = "category", required = false, defaultValue = "accommodations") String category)
            throws IOException {
        Long userId = userDetails != null ? userDetails.getUserId() : null;
        List<FileUploadResponseDTO> dtos = fileUploadService.uploadMultipleImages(files, category, userId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>(true, "Tải nhiều ảnh lên MinIO thành công", dtos));
    }
}
