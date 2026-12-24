package com.jianchuan.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 文件分享关系表
 *
 * <p>一行 = "把 file 从 fromUser 分享给 toUser"。
 * <p>Unique(file_id, to_user_id) 防止重复分享。
 */
@Entity
@Table(name = "file_share",
    uniqueConstraints = @UniqueConstraint(name = "uk_file_to", columnNames = {"file_id", "to_user_id"}),
    indexes = {
        @Index(name = "idx_to_user", columnList = "to_user_id"),
        @Index(name = "idx_file", columnList = "file_id")
    })
@Data
@NoArgsConstructor
public class FileShare {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "file_id", nullable = false)
    private Long fileId;

    @Column(name = "from_user_id", nullable = false)
    private Long fromUserId;

    @Column(name = "to_user_id", nullable = false)
    private Long toUserId;

    private LocalDateTime createTime = LocalDateTime.now();
}
