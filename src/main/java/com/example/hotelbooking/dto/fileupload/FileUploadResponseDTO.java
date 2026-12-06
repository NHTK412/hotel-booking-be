package com.example.hotelbooking.dto.fileupload;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@NoArgsConstructor
@AllArgsConstructor
@Builder
@Getter
@Setter
public class FileUploadResponseDTO {

    private String fileName;
    private String filePath;
    private String objectKey;
    private String url;
    private String contentType;
    private Long size;
}
