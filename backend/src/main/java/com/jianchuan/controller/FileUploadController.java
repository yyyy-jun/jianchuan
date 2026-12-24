package com.jianchuan.controller;

import com.jianchuan.service.FileTransferService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;

/**
 * 文件分块上传 REST 接口
 *
 * <p>接收方（也就是这个服务）收到文件请求同意后，
 * 发送方就开始把文件切成 10MB 的块逐个 POST 到这里。
 *
 * <p>为什么用 MultipartFile 而不是 InputStream？
 * Spring 内置支持，文件稍大时自动落盘，不会撑爆内存。
 *
 * @author 简传开发
 */
@Slf4j
@RestController
@RequestMapping("/upload")
@RequiredArgsConstructor
public class FileUploadController {

    private final FileTransferService fileTransferService;

    /**
     * POST /api/upload/chunk
     * 上传一个文件分块。
     *
     * <p>请求参数（multipart/form-data）：
     * <ul>
     *   <li>fileId       文件唯一 ID（UUID）</li>
     *   <li>fileName     文件名（仅第一个分块需要）</li>
     *   <li>fileSize     文件总大小（仅第一个分块需要）</li>
     *   <li>chunkIndex   当前分块序号（从 0 开始）</li>
     *   <li>totalChunks  总分块数</li>
     *   <li>chunkSize    分块大小（字节）</li>
     *   <li>senderId     发送方 deviceId</li>
     *   <li>file         分块二进制数据</li>
     * </ul>
     *
     * <p>响应：
     * <pre>{"received": 10485760, "done": false, "diskName": null, "message": "ok"}</pre>
     * - received 是累计已接收字节数，前端用来更新进度条
     * - done 表示是否已经全部收齐并合并完成
     * - diskName 在 done=true 时为 download-dir 中的真实落盘文件名（重名带序号），供聊天消息准确引用
     */
    @PostMapping("/chunk")
    public ResponseEntity<Map<String, Object>> uploadChunk(
            @RequestParam("fileId") String fileId,
            @RequestParam(value = "fileName", required = false) String fileName,
            @RequestParam(value = "fileSize", required = false) Long fileSize,
            @RequestParam("chunkIndex") int chunkIndex,
            @RequestParam("totalChunks") int totalChunks,
            @RequestParam(value = "chunkSize", required = false) Long chunkSize,
            @RequestParam("senderId") String senderId,
            @RequestParam("file") MultipartFile file) {

        try {
            long received = fileTransferService.saveChunk(
                fileId, chunkIndex, totalChunks,
                // ★ 流式 InputStream —— MultipartFile 内部已自动落盘（>1MB）
                // 这里 getInputStream() 返回的是文件句柄，不再全量入堆！
                file.getInputStream(),
                fileName, fileSize, senderId
            );
            String diskName = fileTransferService.checkAndFinalize(fileId);
            boolean done = diskName != null;
            Map<String, Object> result = new java.util.HashMap<>();
            result.put("received", received);
            result.put("done", done);
            result.put("diskName", diskName);
            result.put("message", "ok");
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("[简传] 保存分块失败 fileId={} chunk={}/{}: {}", fileId, chunkIndex, totalChunks, e.getMessage(), e);
            Map<String, Object> err = new java.util.HashMap<>();
            err.put("error", "upload_failed");
            err.put("exception", e.getClass().getSimpleName());
            err.put("message", e.getMessage() == null ? "未知错误" : e.getMessage());
            // 把整条 cause chain 拼成一个字符串
            StringBuilder sb = new StringBuilder();
            Throwable t = e;
            while (t != null) {
                sb.append(t.getClass().getSimpleName()).append(": ").append(t.getMessage()).append(" | ");
                t = t.getCause();
            }
            err.put("chain", sb.toString());
            return ResponseEntity.internalServerError().body(err);
        }
    }

    /**
     * POST /api/upload/cancel
     * 取消正在进行的接收（删除临时文件）。
     */
    @PostMapping("/cancel")
    public ResponseEntity<Map<String, Object>> cancelUpload(
            @RequestParam("fileId") String fileId) {
        fileTransferService.cancelTransfer(fileId);
        return ResponseEntity.ok(Map.of("message", "cancelled"));
    }

    /**
     * GET /api/upload/status?fileId=xxx
     * 查询某个文件当前已接收多少字节（续传用）。
     */
    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> getStatus(
            @RequestParam("fileId") String fileId) {
        long received = fileTransferService.getReceivedBytes(fileId);
        return ResponseEntity.ok(Map.of("fileId", fileId, "received", received));
    }
}
