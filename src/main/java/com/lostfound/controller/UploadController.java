package com.lostfound.controller;

import com.lostfound.common.ApiException;
import com.lostfound.common.R;
import com.lostfound.security.AuthSupport;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class UploadController {

    private static final List<String> ALLOWED = List.of(".jpg", ".jpeg", ".png", ".gif", ".webp");

    @Value("${app.upload-dir:uploads}")
    private String uploadDir;

    @PostMapping("/upload")
    public Map<String, Object> upload(@RequestParam(value = "file", required = false) MultipartFile file,
                                      @RequestParam(value = "image", required = false) MultipartFile image,
                                      HttpServletRequest request) {
        AuthSupport.requireUserId(request);

        MultipartFile target = file != null && !file.isEmpty() ? file : image;
        if (target == null || target.isEmpty()) {
            throw new ApiException(400, "未上传文件");
        }
        if (target.getSize() > 5 * 1024 * 1024) {
            throw new ApiException(400, "文件大小不能超过5MB");
        }

        String original = target.getOriginalFilename() == null ? "" : target.getOriginalFilename();
        String ext = "";
        int dot = original.lastIndexOf('.');
        if (dot >= 0) {
            ext = original.substring(dot).toLowerCase(Locale.ROOT);
        }
        if (!ALLOWED.contains(ext)) {
            throw new ApiException(400, "不支持的文件类型");
        }

        try {
            Path dir = Path.of(uploadDir).toAbsolutePath().normalize();
            Files.createDirectories(dir);
            String filename = System.currentTimeMillis() + "-" + Math.round(Math.random() * 1e9) + ext;
            target.transferTo(dir.resolve(filename).toFile());

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("url", "/uploads/" + filename);
            return R.ok(data, "上传成功");
        } catch (Exception e) {
            throw new ApiException(500, "文件保存失败");
        }
    }
}
