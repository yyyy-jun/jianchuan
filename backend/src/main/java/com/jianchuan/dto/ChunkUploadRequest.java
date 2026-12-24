package com.jianchuan.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 文件分块上传请求 DTO（客户端 → 服务端）
 *
 * <p>大文件分块传输的每一个 chunk 都带这个信息。
 * 服务端靠 fileId + chunkIndex 确定写到哪个文件的哪个位置。
 *
 * @author 简传开发
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChunkUploadRequest {

    /** 文件唯一 ID（和 ChatMessage 里的 fileId 一致） */
    private String fileId;

    /** 文件名（仅第一个分块需要带上，用于创建文件） */
    private String fileName;

    /** 文件总大小（仅第一个分块需要） */
    private Long fileSize;

    /** 当前分块序号（从 0 开始） */
    private int chunkIndex;

    /** 总分块数 */
    private int totalChunks;

    /** 分块大小（字节） */
    private Long chunkSize;

    /** 当前分块 MD5（可选，做完整性校验） */
    private String chunkMd5;
}
