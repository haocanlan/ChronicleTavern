package com.chronicle.tavern.service;

import com.chronicle.tavern.common.BusinessException;
import com.chronicle.tavern.config.TavernProperties;
import com.chronicle.tavern.dto.FileUploadResponse;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class FileStorageService {

    private static final long MAX_IMAGE_BYTES = 5L * 1024 * 1024;
    private static final DateTimeFormatter YEAR_MONTH = DateTimeFormatter.ofPattern("yyyy/MM");

    private static final Set<String> ALLOWED_CATEGORIES = Set.of("avatars");

    private static final Map<String, String> CONTENT_TYPE_TO_EXT = Map.of(
            "image/png", "png",
            "image/jpeg", "jpg",
            "image/jpg", "jpg",
            "image/webp", "webp",
            "image/gif", "gif"
    );

    private static final Set<String> ALLOWED_EXTS = Set.of("png", "jpg", "jpeg", "webp", "gif");

    private final TavernProperties properties;

    public FileStorageService(TavernProperties properties) {
        this.properties = properties;
    }

    public FileUploadResponse storeImage(MultipartFile file, String category) {
        if (file == null || file.isEmpty()) {
            throw BusinessException.badRequest("请选择要上传的图片文件");
        }
        if (file.getSize() > MAX_IMAGE_BYTES) {
            throw BusinessException.badRequest("图片大小不能超过 5MB");
        }

        String safeCategory = (category == null || category.isBlank()) ? "avatars" : category.trim().toLowerCase();
        if (!ALLOWED_CATEGORIES.contains(safeCategory)) {
            throw BusinessException.badRequest("仅支持头像图片上传（category=avatars），不支持分类：" + safeCategory);
        }

        String ext = resolveExtension(file);
        String datePath = LocalDate.now().format(YEAR_MONTH);
        String fileName = UUID.randomUUID().toString().replace("-", "") + "." + ext;

        Path root = Paths.get(properties.getStorage().getUploadDir()).toAbsolutePath().normalize();
        Path targetDir = root.resolve(safeCategory).resolve(datePath).normalize();
        if (!targetDir.startsWith(root)) {
            throw BusinessException.badRequest("非法的存储路径");
        }

        try {
            Files.createDirectories(targetDir);
            Path targetFile = targetDir.resolve(fileName);
            file.transferTo(targetFile);
        } catch (IOException ex) {
            throw new IllegalStateException("保存上传文件失败", ex);
        }

        String publicUrl = normalizeUrlPrefix() + "/" + safeCategory + "/" + datePath + "/" + fileName;
        return new FileUploadResponse(
                publicUrl,
                file.getOriginalFilename(),
                file.getSize(),
                file.getContentType()
        );
    }

    private String normalizeUrlPrefix() {
        String prefix = properties.getStorage().getUrlPrefix();
        if (prefix == null || prefix.isBlank()) {
            return "/uploads";
        }
        if (!prefix.startsWith("/")) {
            prefix = "/" + prefix;
        }
        if (prefix.endsWith("/")) {
            prefix = prefix.substring(0, prefix.length() - 1);
        }
        return prefix;
    }

    private String resolveExtension(MultipartFile file) {
        String contentType = file.getContentType();
        if (contentType != null) {
            String normalized = contentType.toLowerCase().split(";")[0].trim();
            String mapped = CONTENT_TYPE_TO_EXT.get(normalized);
            if (mapped != null) {
                return mapped;
            }
        }
        String originalName = file.getOriginalFilename();
        if (originalName != null && originalName.contains(".")) {
            String ext = originalName.substring(originalName.lastIndexOf('.') + 1).toLowerCase().trim();
            if (ALLOWED_EXTS.contains(ext)) {
                return "jpeg".equals(ext) ? "jpg" : ext;
            }
        }
        throw BusinessException.badRequest("仅支持上传 PNG、JPG、WEBP 或 GIF 格式的图片");
    }
}
