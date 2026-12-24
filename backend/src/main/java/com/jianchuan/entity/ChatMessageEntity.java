package com.jianchuan.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** 永久聊天消息；正常记录不设置过期时间，删除采用逻辑删除 */
@Entity
@Table(name = "chat_message",
    uniqueConstraints = @UniqueConstraint(name = "uk_chat_sender_client", columnNames = {"sender_id", "client_msg_id"}),
    indexes = {
        @Index(name = "idx_chat_conversation_id", columnList = "conversation_key,id"),
        @Index(name = "idx_chat_sender", columnList = "sender_id")
    })
@Data
@NoArgsConstructor
public class ChatMessageEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 私聊为 P:小用户ID:大用户ID，群聊为 G:群ID */
    @Column(name = "conversation_key", nullable = false, length = 100)
    private String conversationKey;

    @Column(name = "sender_id", nullable = false)
    private Long senderId;

    /** 私聊接收者；群聊为空 */
    @Column(name = "receiver_id")
    private Long receiverId;

    /** 群聊 ID；私聊为空 */
    @Column(name = "group_id")
    private Long groupId;

    @Column(name = "client_msg_id", length = 64)
    private String clientMsgId;

    @Column(name = "content_type", nullable = false, length = 20)
    private String contentType = "TEXT";

    @Column(columnDefinition = "TEXT")
    private String content;

    @Column(name = "file_id", length = 64)
    private String fileId;

    @Column(name = "file_name")
    private String fileName;

    /** 服务器 download-dir 中的真实落盘文件名（重名时带 (1) 序号），用于准确下载 */
    @Column(name = "disk_name", length = 255)
    private String diskName;

    @Column(name = "file_size")
    private Long fileSize;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;
}
