package com.jianchuan.service;

import com.jianchuan.config.JianChuanProperties;
import com.jianchuan.dto.ChatMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 文件传输服务
 *
 * <p>处理大文件分块上传/下载的核心逻辑：
 * <ul>
 *   <li>上传：客户端把文件按 10MB 一块切开，逐块 PUT 到 /api/upload</li>
 *   <li>接收：每收到一块就追加写入临时文件，全部收齐后原子性 rename 成最终文件</li>
 *   <li>续传：临时文件 + doneChunks 记录已收块，断线重连后从断点继续</li>
 * </ul>
 *
 * <p>文件传输流程总览：
 * <pre>
 * 发送方                         接收方（本服务）
 *   │  FILE_REQUEST ──────────►│  收到请求，弹窗让用户确认
 *   │◄────────── FILE_ACCEPT    │  用户同意
 *   │  PUT /api/upload(chunk0) ──►│
 *   │  PUT /api/upload(chunk1) ──►│   边收边写临时文件
 *   │  ...                      │
 *   │  PUT /api/upload(last) ────►│  全部收齐，合并 + rename
 *   │  FILE_DONE ──────────────►│  通知完成
 * </pre>
 *
 * @author 简传开发
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FileTransferService {

    private final JianChuanProperties props;

    /**
     * 正在接收中的文件：fileId → TransferContext
     * 用 ConcurrentHashMap 保证并发安全。
     */
    private final Map<String, TransferContext> transfers = new ConcurrentHashMap<>();

    /**
     * 接收方收到的文件分块上下文。
     */
    public static class TransferContext {
        public String fileId;
        public String fileName;
        public long fileSize;
        public int totalChunks;
        public Path tempFile;           // 正在写入的临时文件（.part 后缀）
        public Map<Integer, Boolean> doneChunks;  // 已收分块集合（用 Map 模拟 Set，线程安全）
        public long receivedBytes;      // 已收字节数
        public String senderDeviceId;   // 发送方
    }

    // ========== 上传相关 ==========

    /**
     * 保存一个分块到临时文件。
     *
     * @param fileId      文件唯一 ID
     * @param chunkIndex  当前分块序号（从 0 开始）
     * @param totalChunks 总分块数
     * @param chunkData   分块原始字节
     * @param fileName    文件名（仅 chunkIndex=0 时需要）
     * @param fileSize    文件总大小（仅 chunkIndex=0 时需要）
     * @return 当前已接收字节总数
     */
    public synchronized long saveChunk(String fileId, int chunkIndex, int totalChunks,
                                        InputStream chunkStream, String fileName, Long fileSize,
                                        String senderDeviceId) throws IOException {
        TransferContext ctx = transfers.get(fileId);

        // 第一个分块：创建上下文
        if (ctx == null) {
            String safeFileName = fileName == null ? "unnamed" : fileName
                .replaceAll("[\\\\/:*?\"<>|]", "_");
            ctx = new TransferContext();
            ctx.fileId = fileId;
            ctx.fileName = safeFileName;
            ctx.fileSize = fileSize;
            ctx.totalChunks = totalChunks;
            ctx.senderDeviceId = senderDeviceId;
            ctx.tempFile = Paths.get(props.getDownloadDir(), safeFileName + ".part");
            ctx.doneChunks = new ConcurrentHashMap<>();
            ctx.receivedBytes = 0;
            transfers.put(fileId, ctx);

            // 确保父目录存在
            Path parent = ctx.tempFile.getParent();
            if (parent != null) Files.createDirectories(parent);
            else Files.createDirectories(Paths.get(props.getDownloadDir()));

            log.info("[简传] 开始接收文件: id={}, name={}, size={}, chunks={}",
                fileId, safeFileName, fileSize != null ? fileSize : "?", totalChunks);
        }

        // 已经收过这个块了，直接返回（防重发）
        if (ctx.doneChunks.containsKey(chunkIndex)) {
            return ctx.receivedBytes;
        }

        long offset = chunkIndex * props.getChunkSize();

        // ★ 关键：FileOutputStream(file, true) 追加模式 + FileChannel.position() seek
        // 之前没加 append=true → 每次打开 TRUNCATE 已有文件 → chunk0 数据丢失！
        // 同时用 InputStream 流式读（不一次性全量进堆），大文件也安全
        long chunkLen = 0;
        IOException lastError = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try (FileOutputStream fos = new FileOutputStream(ctx.tempFile.toFile(), true);
                 BufferedInputStream bis = new BufferedInputStream(chunkStream, 64 * 1024)) {
                FileChannel ch = fos.getChannel();
                ch.position(offset);  // seek 到目标偏移
                // 从 InputStream 流式写入 FileOutputStream（8KB buffer）
                byte[] buf = new byte[8192];
                int n;
                long written = 0;
                while ((n = bis.read(buf)) != -1) {
                    fos.write(buf, 0, n);
                    written += n;
                }
                chunkLen = written;
                lastError = null;
                break;
            } catch (IOException e) {
                lastError = e;
                log.warn("[简传] 写入分块失败 (attempt {}/3), 稍后重试: {}", attempt + 1, e.getMessage());
                try { Thread.sleep(200); } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new IOException("写入被中断", ie);
                }
            }
        }
        if (lastError != null) throw lastError;

        ctx.doneChunks.put(chunkIndex, true);
        ctx.receivedBytes += chunkLen;
        return ctx.receivedBytes;
    }

    /**
     * 检查文件是否收齐，收齐则合并（rename .part → 最终文件名）。
     * 每次 saveChunk 后调用。
     *
     * @return 合并完成时返回 download-dir 中的真实磁盘文件名（重名可能带 (1) 序号），未完成返回 null
     */
    public String checkAndFinalize(String fileId) throws IOException {
        TransferContext ctx = transfers.get(fileId);
        if (ctx == null) return null;

        if (ctx.doneChunks.size() >= ctx.totalChunks) {
            // 所有分块收齐了，把 .part 文件重命名成正式文件名
            Path finalFile = Paths.get(props.getDownloadDir(), ctx.fileName);

            // 如果目标文件已存在（重名），加序号
            if (Files.exists(finalFile)) {
                String name = ctx.fileName;
                int dot = name.lastIndexOf('.');
                String base = dot > 0 ? name.substring(0, dot) : name;
                String ext = dot > 0 ? name.substring(dot) : "";
                int seq = 1;
                while (Files.exists(finalFile)) {
                    finalFile = Paths.get(props.getDownloadDir(),
                        String.format("%s (%d)%s", base, seq++, ext));
                }
            }

            // 三种 rename 方式依次尝试（Windows 上 ATOMIC_MOVE 偶发会因文件占用失败）
            boolean renamed = false;
            try {
                Files.move(ctx.tempFile, finalFile, StandardCopyOption.ATOMIC_MOVE);
                renamed = true;
            } catch (IOException e) {
                log.warn("[简传] ATOMIC_MOVE 失败，尝试普通 move: {}", e.getMessage());
                try {
                    Files.move(ctx.tempFile, finalFile, StandardCopyOption.REPLACE_EXISTING);
                    renamed = true;
                } catch (IOException e2) {
                    log.warn("[简传] 普通 move 也失败，尝试 copy+delete: {}", e2.getMessage());
                    Files.copy(ctx.tempFile, finalFile, StandardCopyOption.REPLACE_EXISTING);
                    Files.deleteIfExists(ctx.tempFile);
                    renamed = true;
                }
            }
            if (!renamed) {
                throw new IOException("无法将 " + ctx.tempFile + " 重命名为 " + finalFile);
            }
            transfers.remove(fileId);

            String diskName = finalFile.getFileName().toString();
            log.info("[简传] 文件接收完成: fileId={}, diskName={} ({} bytes)", fileId, diskName, ctx.fileSize);
            return diskName;
        }
        return null;
    }

    /**
     * 取消接收 —— 删除临时文件。
     */
    public void cancelTransfer(String fileId) {
        TransferContext ctx = transfers.remove(fileId);
        if (ctx != null) {
            try {
                Files.deleteIfExists(ctx.tempFile);
                log.info("[简传] 已取消接收: {}", ctx.fileName);
            } catch (IOException e) {
                log.warn("[简传] 删除临时文件失败", e);
            }
        }
    }

    /**
     * 查询某个文件当前已接收的字节数（供续传/进度查询用）。
     */
    public long getReceivedBytes(String fileId) {
        TransferContext ctx = transfers.get(fileId);
        return ctx == null ? 0 : ctx.receivedBytes;
    }

    // ========== 下载相关 ==========

    /**
     * 按分块读取本地文件（给发送方用的"反向传输"——对方从我们这里拉文件）。
     *
     * @param filePath    文件路径
     * @param chunkIndex  分块序号
     * @param chunkSize   分块大小
     * @return 分块字节，文件读完时返回 null
     */
    public byte[] readChunk(String filePath, int chunkIndex, long chunkSize) throws IOException {
        Path path = Paths.get(filePath);
        if (!Files.exists(path)) return null;

        long fileSize = Files.size(path);
        long offset = chunkIndex * chunkSize;
        if (offset >= fileSize) return null;  // 已经读完

        int len = (int) Math.min(chunkSize, fileSize - offset);
        byte[] buf = new byte[len];

        try (RandomAccessFile raf = new RandomAccessFile(path.toFile(), "r")) {
            raf.seek(offset);
            raf.readFully(buf);
        }
        return buf;
    }

    // ========== WebSocket 消息回调 ==========

    /**
     * 收到文件相关的 WebSocket 消息时更新内部状态。
     * 目前主要处理 FILE_CANCEL。
     */
    public void onFileMessage(ChatMessage msg) {
        if ("FILE_CANCEL".equals(msg.getType()) && msg.getFileId() != null) {
            cancelTransfer(msg.getFileId());
        }
    }
}
