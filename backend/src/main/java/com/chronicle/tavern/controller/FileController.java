package com.chronicle.tavern.controller;

import com.chronicle.tavern.common.ApiResponse;
import com.chronicle.tavern.dto.FileUploadResponse;
import com.chronicle.tavern.security.CurrentUserContext;
import com.chronicle.tavern.service.FileStorageService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/files")
public class FileController {

    private final FileStorageService fileStorageService;

    public FileController(FileStorageService fileStorageService) {
        this.fileStorageService = fileStorageService;
    }

    @PostMapping("/upload")
    public ApiResponse<FileUploadResponse> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "category", defaultValue = "avatars") String category
    ) {
        CurrentUserContext.requireUserId();
        return ApiResponse.ok("上传成功", fileStorageService.storeImage(file, category));
    }
}
