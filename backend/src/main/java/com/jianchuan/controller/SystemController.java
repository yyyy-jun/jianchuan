package com.jianchuan.controller;

import com.jianchuan.config.JianChuanProperties;
import com.jianchuan.entity.User;
import com.jianchuan.service.SystemConfigService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.io.File;
import java.io.IOException;
import java.util.*;

/**
 * 系统相关工具接口
 */
@Slf4j
@RestController
@RequestMapping("/system")
@RequiredArgsConstructor
public class SystemController {

    private final JianChuanProperties props;
    private final SystemConfigService systemConfig;

    // ========== 全局配置 ==========

    /**
     * GET /api/system/config
     * 拉取公开的系统配置（前端 Login 页用，不需要登录）
     */
    @GetMapping("/config")
    public Map<String, Object> getConfig() {
        Map<String, Object> r = new HashMap<>();
        r.put("code", 0);
        r.put("data", Map.of("registerEnabled", systemConfig.isRegisterEnabled()));
        return r;
    }

    /**
     * PUT /api/system/config/register — 切换注册开关（仅 ADMIN）
     */
    @PutMapping("/config/register")
    public Map<String, Object> setRegisterEnabled(@RequestBody RegisterDTO body, HttpServletRequest req) {
        Object u = req.getAttribute("currentUser");
        if (!(u instanceof User user) || !user.isSuperAdmin()) {
            return Map.of("code", 403, "msg", "只有超级管理员能修改系统配置");
        }
        systemConfig.setRegisterEnabled(body.enabled);
        return Map.of("code", 0, "data", Map.of("registerEnabled", body.enabled));
    }

    @Data public static class RegisterDTO { public boolean enabled; }

    /**
     * GET /api/system/open-folder
     * 在服务器上打开下载目录（Windows Explorer）。
     */
    @GetMapping("/open-folder")
    public Map<String, Object> openFolder() {
        String dir = props.getDownloadDir();
        Map<String, Object> result = new HashMap<>();
        try {
            File folder = new File(dir);
            if (!folder.exists()) {
                folder.mkdirs();
            }
            String os = System.getProperty("os.name", "").toLowerCase();
            ProcessBuilder pb;
            if (os.contains("win")) {
                pb = new ProcessBuilder("explorer", dir);
            } else if (os.contains("mac")) {
                pb = new ProcessBuilder("open", dir);
            } else {
                pb = new ProcessBuilder("xdg-open", dir);
            }
            pb.start();
            result.put("ok", true);
            result.put("message", "已打开文件夹: " + dir);
        } catch (IOException e) {
            log.warn("打开文件夹失败: {}", e.getMessage());
            result.put("ok", false);
            result.put("message", "打开失败: " + e.getMessage());
        }
        return result;
    }

    /**
     * GET /api/system/diagnose-write
     * 诊断后端能不能在 download-dir 下创建/写入文件。
     */
    @GetMapping("/diagnose-write")
    public Map<String, Object> diagnoseWrite() {
        Map<String, Object> result = new HashMap<>();
        String dir = props.getDownloadDir();
        File d = new File(dir);
        result.put("dir", dir);
        result.put("dir.exists", d.exists());
        result.put("dir.isDirectory", d.isDirectory());
        result.put("dir.canRead", d.canRead());
        result.put("dir.canWrite", d.canWrite());
        result.put("dir.absolute", d.getAbsolutePath());
        result.put("user.name", System.getProperty("user.name"));
        result.put("user.home", System.getProperty("user.home"));

        // 测试创建临时文件
        String testFileName = "diag-" + System.currentTimeMillis() + ".txt";
        File testFile = new File(d, testFileName);
        result.put("testFile", testFile.getAbsolutePath());

        try {
            // 1. 直接用 FileOutputStream 创建
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(testFile)) {
                fos.write("diagnosis ok".getBytes());
            }
            result.put("fos.create", "OK");
            result.put("fos.canRead", testFile.canRead());
            result.put("fos.canWrite", testFile.canWrite());

            // 2. 用 FileChannel position + write（和 upload 一样）
            try (java.io.FileOutputStream fos2 = new java.io.FileOutputStream(testFile)) {
                java.nio.channels.FileChannel ch = fos2.getChannel();
                ch.position(0);
                fos2.write("channel write test".getBytes());
            }
            result.put("channel.write", "OK");

            // 3. 用 RandomAccessFile
            try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(testFile, "rw")) {
                raf.seek(17);
                raf.write("raf ok".getBytes());
            }
            result.put("raf.rw", "OK");

            // 清理
            testFile.delete();
        } catch (Throwable t) {
            result.put("test.exception", t.getClass().getSimpleName() + ": " + t.getMessage());
            result.put("test.class", t.getClass().getName());
            result.put("test.cause", t.getCause() != null ? t.getCause().getClass().getSimpleName() + ": " + t.getCause().getMessage() : "null");
        }

        return result;
    }

    /**
     * GET /api/system/download-dir
     * 返回服务器下载目录路径（前端展示用）。
     */
    @GetMapping("/download-dir")
    public Map<String, Object> getDownloadDir() {
        Map<String, Object> result = new HashMap<>();
        result.put("ok", true);
        result.put("path", props.getDownloadDir());
        return result;
    }
}
