package com.jianchuan.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "chat_group_member",
    uniqueConstraints = @UniqueConstraint(name = "uk_chat_group_user", columnNames = {"group_id", "user_id"}),
    indexes = {
        @Index(name = "idx_chat_member_user", columnList = "user_id"),
        @Index(name = "idx_chat_member_group", columnList = "group_id")
    })
@Data
@NoArgsConstructor
public class ChatGroupMember {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "group_id", nullable = false)
    private Long groupId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "joined_at", nullable = false)
    private LocalDateTime joinedAt = LocalDateTime.now();

    public ChatGroupMember(Long groupId, Long userId) {
        this.groupId = groupId;
        this.userId = userId;
    }
}
