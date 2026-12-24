package com.jianchuan.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 设备信息 DTO
 *
 * <p>局域网发现到的每个简传客户端对应一个 DeviceInfo。
 * UDP 广播 + WebSocket 连接成功后，都会更新这个对象的在线状态。
 *
 * @author 简传开发
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DeviceInfo {

    /** 设备唯一 ID（UUID，首次启动生成并保存本地） */
    private String deviceId;

    /** 设备名（用户可在界面修改） */
    private String deviceName;

    /** IP 地址 */
    private String ip;

    /** HTTP 服务端口（默认 8080） */
    private int port;

    /** 是否在线（WebSocket 连接状态） */
    private boolean online;

    /** 最后一次心跳时间戳 */
    private Long lastSeen;
}
