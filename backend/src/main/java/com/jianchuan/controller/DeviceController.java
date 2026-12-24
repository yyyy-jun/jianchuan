package com.jianchuan.controller;

import com.jianchuan.config.JianChuanProperties;
import com.jianchuan.dto.DeviceInfo;
import com.jianchuan.service.DeviceDiscoverService;
import com.jianchuan.service.DeviceManagerService;
import com.jianchuan.service.DeviceRegistryService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 设备管理 REST 接口
 *
 * <h3>中心化架构说明</h3>
 * <pre>
 *  ┌─────────────────────────────────────────┐
 *  │  中心服务器（唯一跑后端的机器）            │
 *  │  - Spring Boot :8080                   │
 *  │  - Redis :6379（所有客户端共享）          │
 *  │  - Vite 前端 :5173                      │
 *  └──────────────┬──────────────────────────┘
 *                 ▲
 *                 │  HTTP + WebSocket（客户端 IP = getRemoteAddr()）
 *                 │
 *        ┌────────┴────────┐
 *        ▼                  ▼
 *   客户端 102          客户端 103
 *  （只跑浏览器）      （只跑浏览器）
 * </pre>
 *
 * <h3>为什么用 getRemoteAddr()？</h3>
 * 后端永远只跑在中心服务器上（101），但浏览器可能来自任何一台机器（102/103）。
 * {@code request.getRemoteAddr()} 返回的是**发起请求的那个浏览器所在机器的真实 IP**，
 * 这正是我们想知道的"这个客户端是谁"。
 *
 * @author 简传开发
 */
@RestController
@RequestMapping("/devices")
@RequiredArgsConstructor
public class DeviceController {

    private final DeviceManagerService deviceManager;
    private final DeviceDiscoverService deviceDiscover;
    private final DeviceRegistryService registry;
    private final JianChuanProperties props;

    /**
     * GET /api/devices/me
     *
     * <h4>职责</h4>
     * <ol>
     *   <li>从请求头或 Cookie 里拿前端传来的 deviceId（前端存在 localStorage 里）</li>
     *   <li>没有就生成一个新的（UUID）</li>
     *   <li>从 {@code request.getRemoteAddr()} 拿**发起请求的客户端 IP**（不是服务器自己的！）</li>
     *   <li>把这个客户端注册到 Redis（中心化设备目录）</li>
     *   <li>返回给前端</li>
     * </ol>
     *
     * <h4>关于 IP 头的处理</h4>
     * 如果有反向代理（Nginx），getRemoteAddr() 会拿到代理 IP（127.0.0.1），
     * 此时要从 X-Forwarded-For / X-Real-IP 头里拿真实 IP。
     * 中心服务器直连客户端时这些头不会有，走 getRemoteAddr() 就够了。
     */
    @GetMapping("/me")
    public Map<String, Object> getSelf(
            HttpServletRequest request,
            @RequestHeader(value = "X-Device-Id", required = false) String headerDeviceId,
            @RequestHeader(value = "X-Device-Name", required = false) String headerDeviceName) {

        // 1. 拿客户端真实 IP
        String clientIp = extractClientIp(request);

        // 2. deviceId：前端带了就用，没带就生成一个新的
        String deviceId = (headerDeviceId != null && !headerDeviceId.isEmpty())
            ? headerDeviceId
            : "client-" + UUID.randomUUID().toString().replace("-", "");

        // 3. deviceName：前端带了就用，没带就用 "浏览器@IP"
        String deviceName = (headerDeviceName != null && !headerDeviceName.isEmpty())
            ? headerDeviceName
            : "浏览器@" + clientIp;

        // 4. 注册到 Redis（中心化设备目录）
        try {
            registry.registerClient(deviceId, deviceName, clientIp, 8080);
        } catch (Exception e) {
            // Redis 挂了就静默降级，不影响 API 返回
        }

        // 5. 同时注册到本地 DeviceManager（WebSocket 在线状态用）
        DeviceInfo clientInfo = DeviceInfo.builder()
            .deviceId(deviceId)
            .deviceName(deviceName)
            .ip(clientIp)
            .port(8080)
            .online(false)   // HTTP 请求不代表 WebSocket 已连接
            .lastSeen(System.currentTimeMillis())
            .build();
        deviceManager.registerDevice(clientInfo);

        return Map.of(
            "deviceId", deviceId,
            "deviceName", deviceName,
            "ip", clientIp,
            "port", 8080
        );
    }

    /**
     * 从 HttpServletRequest 里提取客户端真实 IP。
     * 优先顺序：X-Forwarded-For 最后一个 → X-Real-IP → getRemoteAddr()。
     */
    private String extractClientIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isEmpty()) {
            // X-Forwarded-For 是逗号分隔的 IP 列表，最后一个通常是直接发起请求的
            String[] parts = xff.split(",");
            return parts[parts.length - 1].trim();
        }
        String realIp = request.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isEmpty()) {
            return realIp.trim();
        }
        // 直连场景下直接拿
        return request.getRemoteAddr();
    }

    // ====================================================================
    // 以下接口和之前一样，没改
    // ====================================================================

    @GetMapping
    public List<DeviceInfo> listAll() {
        return deviceManager.listAll();
    }

    @GetMapping("/online")
    public List<DeviceInfo> listOnline() {
        return deviceManager.listOnline();
    }

    @GetMapping("/{deviceId}")
    public DeviceInfo getOne(@PathVariable String deviceId) {
        return deviceManager.find(deviceId);
    }

    @GetMapping("/config")
    public Map<String, Object> getConfig() {
        return Map.of(
            "downloadDir", props.getDownloadDir(),
            "chunkSize", props.getChunkSize(),
            "discoverPort", props.getDiscoverPort()
        );
    }

    /**
     * GET /api/devices/probe?ip=192.168.0.102
     * 主动向指定 IP 发 UDP 探测包（兜底）。
     */
    @GetMapping("/probe")
    public Map<String, Object> probeDevice(@RequestParam String ip) {
        try {
            DeviceInfo self = deviceManager.getSelf();
            String selfIp = deviceDiscover.getLocalIp();

            String json = String.format(
                "{\"deviceId\":\"%s\",\"deviceName\":\"%s\",\"ip\":\"%s\",\"port\":%d,\"probe\":true}",
                self.getDeviceId(), self.getDeviceName(), selfIp, self.getPort()
            );

            byte[] data = json.getBytes(StandardCharsets.UTF_8);
            DatagramSocket sock = new DatagramSocket();
            sock.setBroadcast(false);
            DatagramPacket pkt = new DatagramPacket(
                data, data.length,
                InetAddress.getByName(ip), props.getDiscoverPort()
            );
            sock.send(pkt);
            sock.close();

            return Map.of(
                "ok", true,
                "message", "已向 " + ip + ":" + props.getDiscoverPort() + " 发送探测包"
            );

        } catch (Exception e) {
            return Map.of("ok", false, "message", "探测失败: " + e.getMessage());
        }
    }

    /**
     * POST /api/devices/add?ip=xxx&port=8080
     * 手动添加设备（兜底）。
     */
    @PostMapping("/add")
    public Map<String, Object> addManually(
            @RequestParam String ip,
            @RequestParam(defaultValue = "8080") int port) {
        try {
            DeviceInfo added = DeviceInfo.builder()
                .deviceId("manual-" + ip.replace(".", "-"))
                .deviceName("设备 " + ip)
                .ip(ip)
                .port(port)
                .online(false)
                .lastSeen(System.currentTimeMillis())
                .build();
            deviceManager.registerDevice(added);
            return Map.of("ok", true, "device", added);
        } catch (Exception e) {
            return Map.of("ok", false, "message", e.getMessage());
        }
    }
}
