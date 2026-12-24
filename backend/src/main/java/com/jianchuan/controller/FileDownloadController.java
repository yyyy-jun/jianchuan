package com.jianchuan.controller;

import com.jianchuan.config.JianChuanProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * 文件下载 REST 接口
 *
 * <p>接收方确认要接收后，也可以让发送方通过 HTTP 主动拉取（备用方案）。
 * 主流程是"发送方 POST 分块到接收方"，这里提供"接收方从发送方拉文件"的能力。
 *
 * <p>GET /api/download?fileName=xxx.mp4&chunkIndex=0&chunkSize=10485760
 *
 * @author 简传开发
 */
@RestController
@RequestMapping("/download")
@RequiredArgsConstructor
public class FileDownloadController {

    private final JianChuanProperties props;

    /**
     * GET /api/download
     * 下载完整文件或单个分块。
     *
     * @param fileName download-dir 中的真实磁盘文件名（重名时带 (1) 序号）
     */
    @GetMapping
    public ResponseEntity<Resource> download(
            @RequestParam String fileName) throws MalformedURLException {

        if (fileName == null || fileName.isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        String cleanName = fileName.trim();
        // 只允许 download-dir 下的单层普通文件名，杜绝 ../ 与绝对路径穿越
        if (cleanName.contains("..") || cleanName.contains("/") || cleanName.contains("\\") || cleanName.startsWith(".")) {
            return ResponseEntity.badRequest().build();
        }
        Path root = Paths.get(props.getDownloadDir()).toAbsolutePath().normalize();
        Path filePath = root.resolve(cleanName).normalize();
        if (!filePath.startsWith(root) || !Files.isRegularFile(filePath)) {
            return ResponseEntity.notFound().build();
        }

        Resource resource = new UrlResource(filePath.toUri());
        String encodedName = URLEncoder.encode(cleanName, StandardCharsets.UTF_8).replace("+", "%20");

        // ★ 根据文件扩展名推断 Content-Type —— 浏览器就能直接显示图片而不是下载
        String contentType = guessContentType(cleanName);
        boolean inline = contentType.startsWith("image/") || contentType.startsWith("video/")
                      || "application/pdf".equals(contentType) || contentType.startsWith("text/");

        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(contentType))
            .header(HttpHeaders.CONTENT_DISPOSITION,
                (inline ? "inline" : "attachment") + "; filename*=UTF-8''" + encodedName)
            .body(resource);
    }

    /** 根据扩展名推断 MIME 类型（覆盖常见图片/视频/文档） */
    private String guessContentType(String fileName) {
        String lower = fileName.toLowerCase();
        if (lower.endsWith(".png"))  return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".gif"))  return "image/gif";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".bmp"))  return "image/bmp";
        if (lower.endsWith(".svg"))  return "image/svg+xml";
        if (lower.endsWith(".ico"))  return "image/x-icon";
        if (lower.endsWith(".mp4"))  return "video/mp4";
        if (lower.endsWith(".webm")) return "video/webm";
        if (lower.endsWith(".mov"))  return "video/quicktime";
        if (lower.endsWith(".mp3"))  return "audio/mpeg";
        if (lower.endsWith(".wav"))  return "audio/wav";
        if (lower.endsWith(".pdf"))  return "application/pdf";
        if (lower.endsWith(".txt"))  return "text/plain";
        if (lower.endsWith(".html")) return "text/html";
        // 走不到 → 默认二进制
        return "application/octet-stream";
    }

    /**
     * GET /api/download/list
     * 列出下载目录下所有已接收文件（前端渲染"我收到的文件"列表）。
     */
    @GetMapping("/list")
    public ResponseEntity<?> listDownloads() {
        try {
            Path dir = Paths.get(props.getDownloadDir());
            return ResponseEntity.ok(Files.list(dir)
                .filter(p -> !p.getFileName().toString().endsWith(".part"))
                .filter(Files::isRegularFile)
                .map(this::toFileInfo)
                .toList());
        } catch (Exception e) {
            return ResponseEntity.internalServerError()
                .body(java.util.Map.of("error", e.getMessage()));
        }
    }

    /** 把 Path 转成文件信息 Map，内部吞掉 IOException */
    private java.util.Map<String, Object> toFileInfo(Path p) {
        try {
            return java.util.Map.<String, Object>of(
                "name", p.getFileName().toString(),
                "size", Files.size(p),
                "modified", Files.getLastModifiedTime(p).toMillis()
            );
        } catch (IOException e) {
            return java.util.Map.<String, Object>of(
                "name", p.getFileName().toString(),
                "size", 0L,
                "modified", 0L
            );
        }
    }
}
