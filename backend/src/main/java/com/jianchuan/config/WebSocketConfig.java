package com.jianchuan.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

import com.jianchuan.websocket.ChatWebSocketHandler;
import lombok.RequiredArgsConstructor;

/**
 * WebSocket 配置类
 *
 * <p>注册 {@link ChatWebSocketHandler} 处理实时消息（聊天、文件请求、进度通知）。
 * 所有客户端连接到同一个端点 {@code /ws/chat}，Handler 内部按 deviceId 区分不同用户。
 *
 * @author 简传开发
 */
@Configuration
@EnableWebSocket
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketConfigurer {

    private final ChatWebSocketHandler chatHandler;

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(chatHandler, "/ws/chat")
                .setAllowedOriginPatterns("*");  // 允许跨域 WebSocket 连接
    }
}
