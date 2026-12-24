package com.jianchuan.websocket;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jianchuan.auth.JwtUtil;
import com.jianchuan.dto.ChatMessage;
import com.jianchuan.entity.Permission;
import com.jianchuan.service.GroupService;
import com.jianchuan.service.MessageRouterService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/**
 * WebSocket 聊天消息处理器
 *
 * <h3>连接流程</h3>
 * <pre>
 * 客户端连接 /ws/chat?token=xxx
 *   → afterConnectionEstablished() 等客户端发 AUTH 消息
 * 客户端发 {"type":"AUTH","token":"xxx","clientType":"WEB|DESKTOP"}
 *   → 服务器 JWT 解析出 userId
 *   → 校验是否最新登录令牌；旧令牌直接 KICKED
 *   → 同一账号只保留一条在线连接：新连接上线时向旧连接发 KICKED 并关闭（单端在线）
 *   → 返回 AUTH_OK
 * 之后所有消息按 userId 点对点路由
 * </pre>
 *
 * <h3>消息类型</h3>
 * <ul>
 *   <li>{@code CHAT} — 普通聊天文本（Web 端与桌面端统一落 MySQL）</li>
 *   <li>{@code FILE_OFFER} — 发送方提出发文件（给接收方看详情）</li>
 *   <li>{@code FILE_ACCEPT} / {@code FILE_REJECT} — 接收方回复</li>
 *   <li>{@code FILE_READY} — 发送方说"文件已上传，下载地址 x"</li>
 *   <li>{@code FILE_PROGRESS} — 进度更新</li>
 *   <li>{@code FILE_DONE} / {@code FILE_ERROR} / {@code FILE_CANCEL} — 结束</li>
 *   <li>{@code PING} / {@code PONG} — 心跳</li>
 *   <li>{@code KICKED} — 服务端通知：账号已在其他端登录，当前连接被顶下线</li>
 * </ul>
 */
@Slf4j
@Component
public class ChatWebSocketHandler extends TextWebSocketHandler {

    /** 被顶下线时使用的 WebSocket 关闭码（4000-4999 为应用自定义区间） */
    public static final CloseStatus KICKED_CLOSE_STATUS = new CloseStatus(4001, "kicked");

    private final ObjectMapper objectMapper;
    private final MessageRouterService messageRouter;
    private final JwtUtil jwtUtil;
    private final GroupService groupService;
    private final Executor wsExecutor;

    /** 在线连接表：userId → WebSocketSession（同一账号仅允许单端在线，新连接顶掉旧连接） */
    private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();

    /** 每个账号最近一次登录签发的 token：旧 token 的 WebSocket 重连会被拒绝，避免被顶下线的端反复抢回 */
    private final Map<String, String> activeTokens = new ConcurrentHashMap<>();

    /** 每个连接独立串行发送，避免并发写 WebSocket 和消息乱序 */
    private final Map<String, CompletableFuture<Void>> sendQueues = new ConcurrentHashMap<>();

    public static final String USER_ID_KEY = "userId";
    public static final String CLIENT_TYPE_KEY = "clientType";

    public ChatWebSocketHandler(ObjectMapper objectMapper,
                                MessageRouterService messageRouter,
                                JwtUtil jwtUtil,
                                GroupService groupService,
                                @Qualifier("wsExecutor") Executor wsExecutor) {
        this.objectMapper = objectMapper;
        this.messageRouter = messageRouter;
        this.jwtUtil = jwtUtil;
        this.groupService = groupService;
        this.wsExecutor = wsExecutor;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        log.info("[简传] WebSocket 新连接: {}", session.getId());
        sendRaw(session, "{\"type\":\"CONNECTED\"}");
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        String userId = (String) session.getAttributes().get(USER_ID_KEY);
        String clientType = (String) session.getAttributes().get(CLIENT_TYPE_KEY);
        if (userId != null) {
            // 只移除自己这条连接，避免误删已顶替上来的新连接
            sessions.remove(userId, session);
            log.info("[简传] WebSocket 断开: userId={}, clientType={}, code={}", userId, clientType, status.getCode());
        }
    }

    /**
     * 登录成功时登记最新 token，并把该账号此前在线的连接（桌面端 / 浏览器）顶下线。
     * 由 AuthController.login 调用。
     */
    public void onUserLogin(Long userId, String token) {
        String userIdStr = String.valueOf(userId);
        if (token != null && !token.isBlank()) activeTokens.put(userIdStr, token);
        WebSocketSession old = sessions.get(userIdStr);
        if (old != null) {
            kickSession(old, "您的账号已在其他端登录，当前端已下线");
        }
    }

    /** 主动退出登录时清理令牌绑定（只清自己这次登录的 token） */
    public void onUserLogout(Long userId, String token) {
        if (userId == null) return;
        String userIdStr = String.valueOf(userId);
        if (token != null) activeTokens.remove(userIdStr, token);
        WebSocketSession current = sessions.get(userIdStr);
        if (current != null) {
            sessions.remove(userIdStr, current);
            try { current.close(CloseStatus.NORMAL); } catch (IOException ignored) {}
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        String payload = message.getPayload();

        try {
            ChatMessage chatMsg = objectMapper.readValue(payload, ChatMessage.class);
            if (chatMsg.getTimestamp() == null) {
                chatMsg.setTimestamp(System.currentTimeMillis());
            }

            // AUTH —— 客户端上线注册
            if ("AUTH".equals(chatMsg.getType())) {
                String token = chatMsg.getToken();
                if (token != null) token = token.replace("Bearer ", "");
                Long userId = jwtUtil.getUserId(token);
                if (userId == null) {
                    sendRaw(session, "{\"type\":\"AUTH_FAIL\",\"content\":\"token无效\"}");
                    session.close(CloseStatus.NOT_ACCEPTABLE);
                    return;
                }
                String userIdStr = String.valueOf(userId);
                // 同账号已用新 token 登录过 → 旧 token 的端禁止重新抢占
                String activeToken = activeTokens.get(userIdStr);
                if (activeToken != null && !activeToken.equals(token)) {
                    log.info("[简传] 旧令牌尝试上线被拒绝: userId={}, session={}", userIdStr, session.getId());
                    kickSession(session, "您的账号已在其他端登录，当前端已下线");
                    return;
                }
                activeTokens.put(userIdStr, token);
                String clientType = "DESKTOP".equalsIgnoreCase(chatMsg.getClientType()) ? "DESKTOP" : "WEB";
                session.getAttributes().put(USER_ID_KEY, userIdStr);
                session.getAttributes().put(CLIENT_TYPE_KEY, clientType);
                WebSocketSession previous = sessions.put(userIdStr, session);
                if (previous != null && !previous.getId().equals(session.getId())) {
                    log.info("[简传] 用户 {} 新端上线({})，顶掉旧连接 {}", userIdStr, clientType, previous.getId());
                    kickSession(previous, "您的账号已在其他端登录，当前端已下线");
                }
                // 发消息给前端：注册结果 + userId
                sendRaw(session, objectMapper.writeValueAsString(ChatMessage.builder()
                    .type("AUTH_OK")
                    .from("server")
                    .to(userIdStr)
                    .content("ok")
                    .userId(userIdStr)
                    .timestamp(System.currentTimeMillis())
                    .build()));
                log.info("[简传] 用户 WebSocket 上线: userId={}, clientType={}", userIdStr, clientType);
                return;
            }

            // PING / PONG
            if ("PING".equals(chatMsg.getType())) {
                sendRaw(session, "{\"type\":\"PONG\"}");
                return;
            }
            if ("PONG".equals(chatMsg.getType())) return;

            // ========== 权限校验 ==========
            String userId = (String) session.getAttributes().get(USER_ID_KEY);
            if (userId == null) {
                sendRaw(session, "{\"type\":\"ERROR\",\"content\":\"未认证\"}");
                return;
            }
            String requiredPerm = null;
            if ("CHAT".equals(chatMsg.getType())) {
                requiredPerm = Permission.CHAT_SEND;
            } else if ("FILE_OFFER".equals(chatMsg.getType())) {
                requiredPerm = Permission.FILE_UPLOAD;
            }
            if (requiredPerm != null) {
                List<String> perms = groupService.getUserPermissions(Long.parseLong(userId));
                if (!perms.contains(requiredPerm)) {
                    log.warn("[简传] WS 权限拒绝: userId={} type={} required={}", userId, chatMsg.getType(), requiredPerm);
                    sendRaw(session, objectMapper.writeValueAsString(ChatMessage.builder()
                        .type("PERMISSION_DENIED")
                        .from("server")
                        .to(userId)
                        .content("没有 " + Permission.label(requiredPerm) + " 权限")
                        .build()));
                    return;
                }
            }

            // 始终以 WebSocket 已认证身份和认证时确定的端类型为准，忽略客户端伪造字段
            chatMsg.setFrom(userId);
            Object authClientType = session.getAttributes().get(CLIENT_TYPE_KEY);
            chatMsg.setClientType(authClientType instanceof String ? (String) authClientType : "WEB");
            ChatMessage persisted = messageRouter.route(chatMsg);
            if (persisted != null) {
                // 永久消息写入成功后才通知发送者，前端用 ACK 替换本地临时消息。
                // 回执只发给发起这次发送的这条连接
                sendToSession(session, persisted.toBuilder().type("CHAT_ACK").build());
            }

        } catch (Exception e) {
            log.error("[简传] 处理 WebSocket 消息失败: {}", payload, e);
            sendRaw(session, "{\"type\":\"ERROR\",\"content\":\"" + e.getMessage() + "\"}");
        }
    }

    // ========== 对外工具方法 ==========

    /** 向指定 userId 的在线连接发消息（路由出口），不在线返回 false 由上层走离线暂存 */
    public boolean sendToUser(String userId, ChatMessage message) {
        WebSocketSession session = sessions.get(String.valueOf(userId));
        if (session == null) {
            log.debug("[简传] 目标用户不在线: {}", userId);
            return false;
        }
        if (!session.isOpen()) {
            sessions.remove(String.valueOf(userId), session);
            log.debug("[简传] 目标用户不在线: {}", userId);
            return false;
        }
        return sendToSession(session, message);
    }

    /** 广播 */
    public void broadcast(ChatMessage message) {
        for (Map.Entry<String, WebSocketSession> entry : sessions.entrySet()) {
            WebSocketSession session = entry.getValue();
            if (session.isOpen()) {
                sendToSession(session, message);
            } else {
                sessions.remove(entry.getKey(), session);
            }
        }
    }

    public boolean isOnline(String userId) {
        WebSocketSession session = sessions.get(String.valueOf(userId));
        return session != null && session.isOpen();
    }

    /** 当前在线用户数 */
    public int onlineCount() {
        return (int) sessions.values().stream().filter(WebSocketSession::isOpen).count();
    }

    /** 向被顶下线的连接发 KICKED 通知并关闭，前端收到后不再自动重连 */
    private void kickSession(WebSocketSession session, String reason) {
        Object userId = session.getAttributes().get(USER_ID_KEY);
        if (userId != null) sessions.remove(String.valueOf(userId), session);
        try {
            if (session.isOpen()) {
                sendRaw(session, objectMapper.writeValueAsString(ChatMessage.builder()
                    .type("KICKED")
                    .from("server")
                    .content(reason)
                    .timestamp(System.currentTimeMillis())
                    .build()));
                session.close(KICKED_CLOSE_STATUS);
            }
        } catch (Exception e) {
            log.debug("[简传] 关闭被顶替的会话失败: {}", e.getMessage());
        }
    }

    /**
     * 把业务消息投递到 wsExecutor，当前线程不等待网络写出。
     * 同一 session 的任务通过 CompletableFuture 串联，确保消息按提交顺序发送。
     * 返回值表示消息是否成功进入发送队列。
     */
    private boolean sendToSession(WebSocketSession session, ChatMessage message) {
        if (!session.isOpen()) return false;
        final String json;
        try {
            json = objectMapper.writeValueAsString(message);
        } catch (IOException e) {
            log.warn("[简传] WebSocket 消息序列化失败: {}", e.getMessage());
            return false;
        }

        try {
            CompletableFuture<Void> next = sendQueues.compute(session.getId(), (key, previous) -> {
                CompletableFuture<Void> base = previous == null ? CompletableFuture.completedFuture(null) : previous;
                return base.handle((ignored, error) -> null)
                    .thenRunAsync(() -> writeSerialized(session, json), wsExecutor);
            });
            next.whenComplete((ignored, error) -> sendQueues.remove(session.getId(), next));
            return true;
        } catch (RejectedExecutionException e) {
            log.warn("[简传] WebSocket 发送线程池已关闭，消息未入队");
            return false;
        }
    }

    private void writeSerialized(WebSocketSession session, String json) {
        try {
            // sendRaw 的控制消息也使用同一把锁，避免控制帧与业务帧并发写入
            synchronized (session) {
                if (session.isOpen()) session.sendMessage(new TextMessage(json));
            }
        } catch (IOException | IllegalStateException e) {
            log.warn("[简传] WebSocket 异步发送失败: session={} reason={}", session.getId(), e.getMessage());
        }
    }

    private void sendRaw(WebSocketSession session, String json) {
        try {
            synchronized (session) {
                if (session.isOpen()) session.sendMessage(new TextMessage(json));
            }
        } catch (IOException | IllegalStateException e) {
            log.debug("[简传] WebSocket 控制消息发送失败: {}", e.getMessage());
        }
    }
}
