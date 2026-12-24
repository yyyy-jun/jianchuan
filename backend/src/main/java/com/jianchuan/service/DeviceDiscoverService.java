package com.jianchuan.service;

import com.jianchuan.dto.ChatMessage;
import com.jianchuan.dto.DeviceInfo;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 设备发现服务（UDP 广播）
 *
 * <p>简传最核心的"零配置自动发现"就靠这个类实现：
 * <ol>
 *   <li>每隔 3 秒向局域网广播自己的存在（UDP 9090 端口）</li>
 *   <li>同时在后台监听其他设备发来的广播包</li>
 *   <li>把发现到的设备注册到 {@link DeviceManagerService}，前端就能看到在线列表了</li>
 * </ol>
 *
 * <h3>为什么用 @Lazy 字段注入而不是构造器注入？</h3>
 * <p>DeviceManagerService 也依赖 DeviceDiscoverService，构造器注入会导致循环依赖。
 * 用 {@code @Lazy} 告诉 Spring：先创建这个 Bean 的外壳，真正用到 deviceManager 时再去取。
 *
 * @author 简传开发
 */
@Slf4j
@Service
public class DeviceDiscoverService {

    @Lazy
    @Autowired
    private DeviceManagerService deviceManager;

    private DatagramSocket broadcastSocket;      // 用于发送广播
    private DatagramSocket listenSocket;         // 用于监听广播
    private Thread listenThread;                 // 后台监听线程
    private volatile boolean running = false;    // 监听线程退出标志

    /**
     * 本机"主"IP（选出来的第一个真实局域网网卡，给 API /api/devices/me 返回）。
     * 不保证唯一——如果有多个真实网段，会同时向所有网段发广播。
     */
    private String localIp = "127.0.0.1";

    /**
     * 所有真实网卡对应的广播地址集合。
     * 定时广播时逐个发，确保每个网段都覆盖到。
     */
    private final List<InetAddress> broadcastAddresses = new ArrayList<>();

    /** 本机所有真实 IP（用于过滤自己发的广播包） */
    private final Set<String> allLocalIps = new HashSet<>();

    /**
     * 启动时初始化 UDP 收发。
     * {@link PostConstruct} 保证 Spring Bean 创建完成后立即执行。
     */
    @PostConstruct
    public void init() {
        try {
            // ---------- 第一步：枚举所有网卡，筛选真实局域网网卡 ----------
            Enumeration<NetworkInterface> nets = NetworkInterface.getNetworkInterfaces();
            while (nets.hasMoreElements()) {
                NetworkInterface ni = nets.nextElement();

                // 跳过 down 的网卡、回环、虚拟子接口
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;

                String name = ni.getName().toLowerCase();
                String displayName = ni.getDisplayName() != null ? ni.getDisplayName().toLowerCase() : "";

                // 跳过明显是虚拟网卡的（VPN / 代理 / 虚拟机）
                if (name.contains("vpn") || name.contains("virtual")
                    || name.contains("vmnet") || name.contains("vbox")
                    || name.contains("docker") || name.contains("wsl")
                    || name.contains("tun") || name.contains("tap")
                    || displayName.contains("vpn") || displayName.contains("mihomo")
                    || displayName.contains("虚拟") || displayName.contains("hyper-v")
                    || displayName.contains("radmin")) {
                    log.debug("[简传] 跳过虚拟网卡: {} ({})", ni.getName(), displayName);
                    continue;
                }

                // 遍历这个网卡上的所有 IPv4 地址
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (!(addr instanceof Inet4Address)) continue;  // 跳过 IPv6

                    String ip = addr.getHostAddress();
                    // 跳过回环和链路本地
                    if (ip.startsWith("127.") || ip.startsWith("169.254.")) continue;

                    allLocalIps.add(ip);

                    // 根据网卡的前缀长度推算广播地址
                    InterfaceAddress ifAddr = ni.getInterfaceAddresses().stream()
                        .filter(a -> a.getAddress().equals(addr))
                        .findFirst().orElse(null);

                    String broadcast = computeBroadcast(ip, ifAddr != null ? ifAddr.getNetworkPrefixLength() : 24);
                    if (broadcast != null) {
                        broadcastAddresses.add(InetAddress.getByName(broadcast));
                    }

                    // 主 IP 取第一个 RFC1918 私网地址（最可能是真实 LAN）
                    if (isPrivateIp(ip) && "127.0.0.1".equals(localIp)) {
                        localIp = ip;
                    }

                    log.info("[简传] 发现网卡 {} -> IP: {}  广播: {}", ni.getName(), ip, broadcast);
                }
            }

            // 兜底：如果一个真实网卡都没找到，用 255.255.255.255 尝试
            if (broadcastAddresses.isEmpty()) {
                log.warn("[简传] 未找到真实网卡，使用兜底广播 255.255.255.255");
                broadcastAddresses.add(InetAddress.getByName("255.255.255.255"));
            }
            if ("127.0.0.1".equals(localIp)) {
                try { localIp = InetAddress.getLocalHost().getHostAddress(); } catch (Exception ignored) {}
            }

            // ---------- 第二步：创建 UDP Socket ----------
            try {
                broadcastSocket = new DatagramSocket();
                broadcastSocket.setBroadcast(true);
            } catch (Exception ex) {
                log.warn("[简传] 创建广播 Socket 失败: {}", ex.getMessage());
            }

            try {
                // 监听 Socket 绑定到 0.0.0.0:9090，所有网卡的包都能收到
                listenSocket = new DatagramSocket(9090, InetAddress.getByName("0.0.0.0"));
            } catch (Exception ex) {
                log.warn("[简传] 创建监听 Socket 失败（端口 9090 可能被占用）: {}", ex.getMessage());
            }

            // ---------- 第三步：启动后台监听线程 ----------
            if (listenSocket != null) {
                running = true;
                listenThread = new Thread(this::listenLoop, "jianchuan-discover");
                listenThread.setDaemon(true);
                listenThread.start();
            }

            log.info("[简传] UDP 设备发现已启动  主 IP: {}  广播网段数: {}", localIp, broadcastAddresses.size());

        } catch (Exception e) {
            log.error("[简传] UDP 设备发现启动失败（主功能不受影响）", e);
        }
    }

    /**
     * 计算广播地址。
     *
     * @param ip           本机 IP
     * @param prefixLength 子网掩码前缀（如 24 = 255.255.255.0）
     * @return 广播地址字符串，如 "192.168.0.255"
     */
    private String computeBroadcast(String ip, int prefixLength) {
        try {
            String[] parts = ip.split("\\.");
            if (parts.length != 4) return null;

            // 把 IP 和掩码都转成 32 位整数
            int ipInt = 0;
            for (int i = 0; i < 4; i++) ipInt = (ipInt << 8) | Integer.parseInt(parts[i]);
            int mask = prefixLength >= 32 ? 0xFFFFFFFF : (0xFFFFFFFF << (32 - prefixLength));

            // 广播 = 网络位不变，主机位全 1
            int bcInt = (ipInt & mask) | (~mask);

            return String.format("%d.%d.%d.%d",
                (bcInt >>> 24) & 0xFF,
                (bcInt >>> 16) & 0xFF,
                (bcInt >>> 8) & 0xFF,
                bcInt & 0xFF);
        } catch (Exception e) {
            return null;
        }
    }

    /** 判断是否为 RFC1918 私网地址（局域网常用） */
    private boolean isPrivateIp(String ip) {
        try {
            String[] p = ip.split("\\.");
            int a = Integer.parseInt(p[0]);
            int b = Integer.parseInt(p[1]);
            if (a == 10) return true;
            if (a == 172 && b >= 16 && b <= 31) return true;
            if (a == 192 && b == 168) return true;
            return false;
        } catch (Exception e) { return false; }
    }

    // ====================================================================
    // 后台监听 & 定时广播
    // ====================================================================

    /**
     * 后台监听循环 —— 不断接收其他设备的广播包。
     * 收到的包可能来自任何网卡（因为监听 Socket 绑在 0.0.0.0 上）。
     *
     * <p>关键安全策略：<b>不信任广播包里对方自报的 ip 字段</b>，
     * 而是直接用 UDP 数据包头里的真实源 IP（packet.getAddress()）覆盖。
     * 这样即使对方填错、或者同网段有恶意设备，我们也能准确拿到真实地址。
     */
    private void listenLoop() {
        byte[] buf = new byte[2048];
        while (running) {
            try {
                DatagramPacket packet = new DatagramPacket(buf, buf.length);
                listenSocket.receive(packet);

                // ★★★ 从 UDP 包头拿到真实发送方 IP，这是操作系统填充的，不可能伪造 ★★★
                String realSourceIp = packet.getAddress().getHostAddress();

                String json = new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8);
                log.debug("[简传] 收到广播 from={}  payload={}", realSourceIp, json);

                DeviceInfo remote = parseBroadcast(json);
                if (remote == null) continue;

                // ★★★ 用 UDP 真实源 IP 覆盖掉对方自填的 ip 字段 ★★★
                remote.setIp(realSourceIp);

                // 过滤掉自己发的（本机可能有多张网卡，广播会绕回来）
                if (allLocalIps.contains(realSourceIp)) continue;

                remote.setOnline(true);
                remote.setLastSeen(System.currentTimeMillis());
                deviceManager.registerDevice(remote);
                log.info("[简传] 发现设备: {} ({})", remote.getDeviceName(), realSourceIp);

            } catch (SocketException e) {
                if (running) log.warn("[简传] 监听异常: {}", e.getMessage());
            } catch (Exception e) {
                log.error("[简传] 处理广播包失败", e);
            }
        }
    }

    /**
     * 发送广播 —— 每个网段都发一份。
     * 由定时任务每 3 秒调用一次。
     */
    @Scheduled(fixedRate = 3000)
    public void broadcastMyself() {
        if (!running || broadcastSocket == null || broadcastAddresses.isEmpty()) return;
        try {
            DeviceInfo self = deviceManager.getSelf();
            // 用主 IP 组广播包（对方收到后会根据这个 IP 做过滤）
            String json = String.format(
                "{\"deviceId\":\"%s\",\"deviceName\":\"%s\",\"ip\":\"%s\",\"port\":%d}",
                self.getDeviceId(), self.getDeviceName(), localIp, self.getPort()
            );

            byte[] data = json.getBytes(StandardCharsets.UTF_8);
            // 向每个真实网段的广播地址各发一份
            for (InetAddress bc : broadcastAddresses) {
                try {
                    DatagramPacket packet = new DatagramPacket(data, data.length, bc, 9090);
                    broadcastSocket.send(packet);
                } catch (Exception ex) {
                    log.debug("[简传] 向 {} 广播失败: {}", bc, ex.getMessage());
                }
            }
        } catch (Exception e) {
            log.warn("[简传] 广播发送失败: {}", e.getMessage());
        }
    }

    // ====================================================================
    // JSON 手动解析（避免引入 Jackson 依赖）
    // ====================================================================

    /**
     * 手动解析 UDP 广播的 JSON 字符串。
     * 字段用简单的字符串截取方式提取，够用来做发现了。
     */
    private DeviceInfo parseBroadcast(String json) {
        try {
            String deviceId = extract(json, "deviceId");
            String deviceName = extract(json, "deviceName");
            String ip = extract(json, "ip");
            String portStr = extract(json, "port");
            if (deviceId == null || ip == null || portStr == null) return null;

            return DeviceInfo.builder()
                .deviceId(deviceId)
                .deviceName(deviceName != null ? deviceName : "未知设备")
                .ip(ip)
                .port(Integer.parseInt(portStr))
                .build();
        } catch (Exception e) {
            log.warn("[简传] 广播包解析失败: {}", json);
            return null;
        }
    }

    /** 从 JSON 字符串中提取指定 key 的 value（简单版） */
    private String extract(String json, String key) {
        String quotedKey = "\"" + key + "\"";
        int keyIdx = json.indexOf(quotedKey);
        if (keyIdx < 0) return null;
        int colonIdx = json.indexOf(':', keyIdx + quotedKey.length());
        if (colonIdx < 0) return null;
        int valStart = colonIdx + 1;
        while (valStart < json.length() && json.charAt(valStart) == ' ') valStart++;
        if (valStart >= json.length()) return null;

        if (json.charAt(valStart) == '"') {
            int valEnd = json.indexOf('"', valStart + 1);
            if (valEnd < 0) return null;
            return json.substring(valStart + 1, valEnd);
        } else {
            int valEnd = valStart;
            while (valEnd < json.length() && Character.isDigit(json.charAt(valEnd))) valEnd++;
            return json.substring(valStart, valEnd);
        }
    }

    /** 返回主 IP（供 Controller /api/devices/me 调用） */
    public String getLocalIp() {
        return localIp;
    }

    @PreDestroy
    public void destroy() {
        running = false;
        if (listenSocket != null) listenSocket.close();
        if (broadcastSocket != null) broadcastSocket.close();
        log.info("[简传] UDP 设备发现已关闭");
    }
}
