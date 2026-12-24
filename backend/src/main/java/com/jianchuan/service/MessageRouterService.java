package com.jianchuan.service;

import org.springframework.context.annotation.Lazy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jianchuan.dto.ChatMessage;
import com.jianchuan.websocket.ChatWebSocketHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * 消息路由 + 离线消息暂存
 *
 * <h3>路由规则</h3>
 * <pre>
 *   to = userId → 点对点（优先 WebSocket，对方离线 → Redis 暂存）
 *   to = "ALL"  → 广播所有在线用户
 * </pre>
 *
 * <h3>离线消息暂存</h3>
 * <pre>
 *   List: jianchuan:offline:{toUserId}   —— JSON 数组，最多 100 条
 *   拉取: 用户上线后前端主动 GET /api/auth/offline-messages
 * </pre>
 */
@Slf4j
@Service
public class MessageRouterService {

    private final ChatWebSocketHandler wsHandler;  // @Lazy 打破循环依赖
    private final FileTransferService fileService;
    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final ChatService chatService;

    public MessageRouterService(@Lazy ChatWebSocketHandler wsHandler,
                                FileTransferService fileService,
                                StringRedisTemplate redis,
                                ObjectMapper mapper,
                                ChatService chatService) {
        this.wsHandler = wsHandler;
        this.fileService = fileService;
        this.redis = redis;
        this.mapper = mapper;
        this.chatService = chatService;
    }

    private static final String OFFLINE_KEY_PREFIX = "jianchuan:offline:";
    private static final int MAX_OFFLINE = 100;

    /**
     * 路由消息。
     * WEB 端 CHAT 先永久落库再推送；DESKTOP 端只做合法性校验与实时转发，
     * 历史由各客户端落本机，MySQL 不保存桌面端消息。
     * 文件控制消息和 ALL 广播保持原有实时转发语义，不写入聊天历史。
     */
    public ChatMessage route(ChatMessage message) {
        if ("CHAT".equals(message.getType())) {
            Long senderId = Long.parseLong(message.getFrom());
            boolean desktopOnly = "DESKTOP".equalsIgnoreCase(message.getClientType());
            ChatMessage outbound;
            if (desktopOnly) {
                String target = chatService.validateChatMessage(message, senderId);
                ChatMessage.ChatMessageBuilder builder = message.toBuilder().persisted(false);
                if (target.startsWith("G:")) {
                    builder.groupId(Long.parseLong(target.substring(2)));
                }
                outbound = builder.build();
            } else {
                outbound = chatService.persistMessage(message, senderId);
            }
            if (outbound.getGroupId() != null) {
                for (Long memberId : chatService.getGroupMemberIds(outbound.getGroupId())) {
                    if (!Objects.equals(memberId, senderId)) sendOrStore(memberId, outbound);
                }
            } else {
                sendOrStore(Long.parseLong(outbound.getTo()), outbound);
            }
            return outbound;
        }

        String to = message.getTo();
        if ("ALL".equals(to) || to == null || to.isEmpty()) {
            wsHandler.broadcast(message);
            return null;
        }

        if (isFileType(message.getType())) {
            try { fileService.onFileMessage(message); } catch (Exception e) { log.warn("文件事件处理失败: {}", e.getMessage()); }
        }
        sendOrStore(Long.parseLong(to), message);
        return null;
    }

    /** 删除通知只发给在线成员；离线用户后续历史查询会自动过滤已删除消息 */
    public void notifyDeleted(ChatMessage notification) {
        if (notification.getGroupId() != null) {
            for (Long memberId : chatService.getGroupMemberIds(notification.getGroupId())) {
                wsHandler.sendToUser(String.valueOf(memberId), notification);
            }
        } else {
            wsHandler.sendToUser(notification.getTo(), notification);
            wsHandler.sendToUser(notification.getFrom(), notification);
        }
    }

    /**
     * 群变更通知：解散（DISSOLVED）或成员退出（QUIT）
     * 只推给受影响的成员，前端收到后刷新群列表
     */
    public void notifyGroupChanged(Collection<Long> userIds, Long groupId, String action) {
        ChatMessage notification = ChatMessage.builder()
            .type("GROUP_CHANGED")
            .groupId(groupId)
            .content(action)
            .timestamp(System.currentTimeMillis())
            .build();
        for (Long userId : userIds) {
            wsHandler.sendToUser(String.valueOf(userId), notification);
        }
    }

    private void sendOrStore(Long receiverId, ChatMessage message) {
        String target = String.valueOf(receiverId);
        if (wsHandler.sendToUser(target, message)) return;
        try {
            String json = mapper.writeValueAsString(message);
            String key = OFFLINE_KEY_PREFIX + target;
            redis.opsForList().rightPush(key, json);
            redis.opsForList().trim(key, -MAX_OFFLINE, -1);
            redis.expire(key, 24, TimeUnit.HOURS);
            log.debug("[简传] 消息暂存离线队列: {} → {}", message.getFrom(), target);
        } catch (Exception e) {
            log.warn("[简传] 离线提醒写入失败，永久消息不受影响: {}", e.getMessage());
        }
    }

    /** 拉取某个用户的离线消息（WebMvcConfig 已放行 /auth/**，需在 JwtAuthInterceptor 放行这个方法所在接口时加 Token 校验） */
    public List<ChatMessage> pullOffline(String userId) {
        String key = OFFLINE_KEY_PREFIX + userId;
        List<ChatMessage> result = new ArrayList<>();
        try {
            Long len = redis.opsForList().size(key);
            if (len != null && len > 0) {
                List<String> jsons = redis.opsForList().range(key, 0, -1);
                redis.delete(key); // 读完清空
                if (jsons != null) {
                    for (String j : jsons) {
                        result.add(mapper.readValue(j, ChatMessage.class));
                    }
                }
            }
        } catch (Exception e) {
            log.warn("[简传] 拉离线消息失败: {}", e.getMessage());
        }
        return result;
    }

    private boolean isFileType(String type) {
        return type != null && type.startsWith("FILE");
    }
}
