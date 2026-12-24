package com.jianchuan.service;

import com.jianchuan.dto.DeviceInfo;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Redis 中心化设备注册服务
 *
 * <h3>设计思路</h3>
 * 局域网里有多台机器都在跑简传，传统的 UDP 广播方式容易被：
 * <ul>
 *   <li>VPN / 代理虚拟网卡（Mihomo / Radmin）干扰</li>
 *   <li>跨网段路由器不转发广播</li>
 *   <li>防火墙 / 安全软件拦截</li>
 * </ul>
 *
 * 所以改用一个大家都能连上的 Redis 做"通讯录"：
 * <pre>
 * 每台简传后端启动 → 把自己注册到 Redis
 *                 → 定期心跳刷新 TTL
 *                 → 从 Redis 拉取全局设备列表
 *
 * 任一台机器查设备列表 → 直接从 Redis 拿 → 所有已注册机器
 * 机器掉线 → TTL 过期自动剔除 → 列表实时更新
 * </pre>
 *
 * <h3>Redis Key 设计</h3>
 * <table>
 *   <tr><th>Key</th><th>类型</th><th>内容</th></tr>
 *   <tr><td>jianchuan:devices</td><td>Set</td><td>所有已注册设备的 IP 集合</td></tr>
 *   <tr><td>jianchuan:device:{ip}</td><td>Hash</td><td>单台设备详情（name, port, lastSeen）</td></tr>
 *   <tr><td>TTL</td><td>-</td><td>30 秒；每 10 秒心跳续期</td></tr>
 * </table>
 *
 * <h3>为什么不用 UDP 了？</h3>
 * UDP 广播是无状态、best-effort 的，在代理/VPN 环境下经常收不到；
 * Redis 是 TCP 长连接、有确认、中心化的，只要 Redis 能连上就 100% 可靠。
 *
 * @author 简传开发
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DeviceRegistryService {

    private final StringRedisTemplate redis;

    /** 本机 IP —— 由外部注入，启动时从 DeviceDiscoverService 拿 */
    private String localIp;
    /** 本机设备名 */
    private String localName;
    /** 本机端口（默认 8080） */
    private int localPort = 8080;
    /** 设备唯一 ID */
    private String localDeviceId;

    /** Redis Key 前缀 */
    private static final String PREFIX = "jianchuan";
    /** 全局设备集合 Key */
    private static final String SET_KEY = PREFIX + ":devices";
    /** 单台设备详情 Hash 前缀 */
    private static final String DEVICE_HASH_PREFIX = PREFIX + ":device:";
    /** TTL：30 秒（心跳周期 10 秒，3 次没响应就判离线） */
    private static final Duration TTL = Duration.ofSeconds(30);

    // ====================================================================
    // 启动 / 心跳 / 销毁
    // ====================================================================

    /**
     * 后端服务器注册自己（启动时调一次）。
     */
    public void registerMyself(String deviceId, String name, String ip, int port) {
        this.localDeviceId = deviceId;
        this.localName = name;
        this.localIp = ip;
        this.localPort = port;
        saveToRedis(deviceId, name, ip, port);
        log.info("[简传] 服务器已注册到 Redis: {} ({})", name, ip);
    }

    /**
     * 客户端浏览器注册到 Redis（每次 GET /api/devices/me 调用）。
     * 这是中心化架构下的主要注册入口。
     */
    public void registerClient(String clientDeviceId, String clientName, String clientIp, int clientPort) {
        saveToRedis(clientDeviceId, clientName, clientIp, clientPort);
    }

    /** 统一的 Redis 写入逻辑 */
    private void saveToRedis(String deviceId, String deviceName, String ip, int port) {
        try {
            // Set
            redis.opsForSet().add(SET_KEY, ip);
            redis.expire(SET_KEY, TTL);

            // Hash
            Map<String, String> fields = new HashMap<>();
            fields.put("deviceId", deviceId);
            fields.put("deviceName", deviceName);
            fields.put("ip", ip);
            fields.put("port", String.valueOf(port));
            fields.put("lastSeen", String.valueOf(System.currentTimeMillis()));

            redis.opsForHash().putAll(DEVICE_HASH_PREFIX + ip, fields);
            redis.expire(DEVICE_HASH_PREFIX + ip, TTL);
        } catch (Exception e) {
            log.warn("[简传] Redis 写入失败: {}", e.getMessage());
        }
    }

    /**
     * 每 10 秒心跳 —— 刷新自己的 TTL。
     * 如果 Redis 挂了就静默跳过（下一次心跳会再试）。
     */
    @Scheduled(fixedDelay = 10_000)
    public void heartbeat() {
        if (localIp == null) return;  // 还没注册过

        try {
            // 刷新 Set 的 TTL（加进去本身就能续期）
            redis.opsForSet().add(SET_KEY, localIp);
            redis.expire(SET_KEY, TTL);

            // 刷新自己 Hash 的 TTL
            redis.expire(deviceKey(localIp), TTL);

            // 更新 lastSeen
            redis.opsForHash().put(deviceKey(localIp), "lastSeen", String.valueOf(System.currentTimeMillis()));

        } catch (Exception e) {
            log.warn("[简传] Redis 心跳失败（服务可能短暂不可用）: {}", e.getMessage());
        }
    }

    /**
     * 关闭时主动从 Redis 注销自己 —— 让列表立刻干净。
     * 即使不调用，30s 后 TTL 也会自动过期。
     */
    @PreDestroy
    public void unregisterMyself() {
        if (localIp == null) return;
        try {
            redis.opsForSet().remove(SET_KEY, localIp);
            redis.delete(deviceKey(localIp));
            log.info("[简传] 已从 Redis 注销: {}", localIp);
        } catch (Exception ignored) {}
    }

    // ====================================================================
    // 查询
    // ====================================================================

    /**
     * 从 Redis 拉取全局设备列表。
     * 把 Redis Hash 转成 DeviceInfo 对象。
     */
    public List<DeviceInfo> listAllFromRedis() {
        try {
            Set<String> ips = redis.opsForSet().members(SET_KEY);
            if (ips == null || ips.isEmpty()) return Collections.emptyList();

            return ips.stream()
                .map(ip -> {
                    Map<Object, Object> hash = redis.opsForHash().entries(deviceKey(ip));
                    return buildFromHash(ip, hash);
                })
                .filter(Objects::nonNull)
                .collect(Collectors.toList());

        } catch (Exception e) {
            log.error("[简传] 从 Redis 拉取设备列表失败", e);
            return Collections.emptyList();
        }
    }

    /**
     * 查 Redis 是否能连通。
     */
    public boolean isRedisHealthy() {
        try {
            return Boolean.TRUE.equals(redis.execute(RedisConnection::ping));
        } catch (Exception e) {
            return false;
        }
    }

    // ====================================================================
    // 内部辅助
    // ====================================================================

    /** 构造单台设备的 Hash Key */
    private String deviceKey(String ip) {
        return DEVICE_HASH_PREFIX + ip;
    }

    /** 写入单台设备的 Hash */
    private void saveDeviceHash(String ip, String name, int port, long lastSeen) {
        Map<String, String> fields = new HashMap<>();
        fields.put("deviceId", localDeviceId == null ? "" : localDeviceId);
        fields.put("deviceName", name);
        fields.put("ip", ip);
        fields.put("port", String.valueOf(port));
        fields.put("lastSeen", String.valueOf(lastSeen));

        redis.opsForHash().putAll(deviceKey(ip), fields);
        redis.expire(deviceKey(ip), TTL);
    }

    /** 从 Redis Hash 反序列化出 DeviceInfo */
    private DeviceInfo buildFromHash(String ip, Map<Object, Object> hash) {
        if (hash == null || hash.isEmpty()) return null;

        String deviceName = (String) hash.getOrDefault("deviceName", "未知设备");
        String portStr = (String) hash.getOrDefault("port", "8080");
        String lastSeenStr = (String) hash.getOrDefault("lastSeen", "0");
        String deviceId = (String) hash.getOrDefault("deviceId", "");

        return DeviceInfo.builder()
            .deviceId(deviceId.isEmpty() ? "redis-" + ip.replace(".", "-") : deviceId)
            .deviceName(deviceName)
            .ip(ip)
            .port(Integer.parseInt(portStr))
            .online(true)   // Redis 里存在 = 在线（TTL 内）
            .lastSeen(Long.parseLong(lastSeenStr))
            .build();
    }
}
