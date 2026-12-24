package com.jianchuan.service;

import com.jianchuan.dto.DeviceInfo;
import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * 设备管理器
 *
 * <h3>数据源优先级</h3>
 * <pre>
 *  1. Redis 全局注册表（{@link DeviceRegistryService}）—— 所有已注册的机器，跨后端共享
 *  2. 本地 WebSocket 连接状态 —— 标记在线/离线（Redis 只能表达"是否存在"，不能表达"是否连着 WebSocket"）
 *  3. UDP 广播发现（{@link DeviceDiscoverService}）—— 兜底，干净网络环境下还是能工作
 *  4. 手动添加 —— 用户点"+"按钮，兜底的兜底
 * </pre>
 *
 * <h3>启动流程</h3>
 * <pre>
 *  Spring 上下文初始化
 *    → DeviceDiscoverService @PostConstruct: 拿真实局域网 IP，启动 UDP 监听
 *    → DeviceManagerService @PostConstruct:
 *        a. 从 discover 拿 localIp，构造 self
 *        b. 把 self 注册到 Redis（心跳续期）
 *    → 之后任何查询 listAll() 都从 Redis 拉全局列表
 *    → 每 10s 定时从 Redis 同步一次
 * </pre>
 *
 * <h3>为什么 Redis 比 UDP 广播可靠？</h3>
 * UDP 广播被代理/VPN/虚拟网卡干扰 → 经常收不到
 * Redis 是中心化 TCP 长连接 → 只要 Redis 能连上（101:6379），所有机器 100% 能互相看到
 *
 * @author 简传开发
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DeviceManagerService {

    /**
     * 本地设备 Map：key = deviceId → DeviceInfo
     * 存的是"本机知道的设备"，包括：
     * - 本机自己
     * - WebSocket 连接过来的设备（online = true/false 实时更新）
     * - UDP 广播发现的设备
     * - 手动添加的设备
     */
    private final Map<String, DeviceInfo> devices = new ConcurrentHashMap<>();

    /** 本机信息 */
    @Getter
    private DeviceInfo self;

    /** 设备发现服务（拿真实局域网 IP） */
    private final DeviceDiscoverService discover;

    /** Redis 中心化注册表（全局设备列表来源） */
    private final DeviceRegistryService registry;

    /**
     * 启动时：拿本机 IP + 构造 self + 注册到 Redis。
     */
    @PostConstruct
    public void init() {
        String deviceId = UUID.randomUUID().toString().replace("-", "");
        String deviceName = System.getenv().getOrDefault("COMPUTERNAME", "简传设备");

        // ★ 拿真实局域网 IP
        String localIp = "127.0.0.1";
        try { localIp = discover.getLocalIp(); } catch (Exception ignored) {}

        self = DeviceInfo.builder()
            .deviceId(deviceId)
            .deviceName(deviceName)
            .ip(localIp)
            .port(8080)
            .online(true)
            .lastSeen(System.currentTimeMillis())
            .build();

        devices.put(deviceId, self);

        // ★ 注册到 Redis —— 从此所有机器都能在 Redis 里查到我
        try {
            registry.registerMyself(deviceId, deviceName, localIp, 8080);
        } catch (Exception e) {
            log.warn("[简传] 注册 Redis 失败（Redis 可能没启动？），将降级为仅本地发现: {}", e.getMessage());
        }

        log.info("[简传] 本机初始化完成: ID={}  IP={}  名称={}", deviceId, localIp, deviceName);
    }

    // ====================================================================
    // 注册 / 更新
    // ====================================================================

    /**
     * 注册或更新一个远程设备（UDP 发现 / 手动添加）。
     */
    public void registerDevice(DeviceInfo info) {
        devices.merge(info.getDeviceId(), info, (old, now) -> {
            // 保留 WebSocket 的在线状态（它比 UDP 广播更准）
            if (old != null && old.isOnline()) now.setOnline(true);
            return now;
        });
    }

    /**
     * WebSocket 连接/断开时更新在线状态。
     */
    public void updateOnline(String deviceId, boolean online) {
        DeviceInfo d = devices.get(deviceId);
        if (d != null) {
            d.setOnline(online);
            d.setLastSeen(System.currentTimeMillis());
        }
    }

    // ====================================================================
    // 查询 —— 核心变化：从 Redis 拉全局列表
    // ====================================================================

    /**
     * 获取所有已知设备列表（API /api/devices）。
     *
     * <p>优先从 Redis 拉全局设备（跨后端共享），然后和本地 devices 合并
     * —— Redis 里有所有机器，但 WebSocket 的在线状态只在本地知道。
     */
    public List<DeviceInfo> listAll() {
        // 1. 本地 Map
        Map<String, DeviceInfo> local = new HashMap<>(devices);

        // 2. 从 Redis 拉全局（如果 Redis 可用）
        try {
            List<DeviceInfo> fromRedis = registry.listAllFromRedis();
            for (DeviceInfo redisDevice : fromRedis) {
                DeviceInfo existing = local.get(redisDevice.getDeviceId());
                if (existing == null) {
                    // Redis 有、本地没有 → 加进来（Redis 里有就是在线的）
                    local.put(redisDevice.getDeviceId(), redisDevice);
                } else {
                    // 两边都有 → 保留本地的 WebSocket 在线状态，更新其他字段
                    existing.setDeviceName(redisDevice.getDeviceName());
                    existing.setIp(redisDevice.getIp());
                    existing.setPort(redisDevice.getPort());
                    existing.setLastSeen(redisDevice.getLastSeen());
                    // online 不覆盖：WebSocket 的实时状态优先于 Redis 的"存在性"
                }
            }
        } catch (Exception e) {
            log.debug("[简传] Redis 拉取失败，使用本地列表: {}", e.getMessage());
        }

        return new ArrayList<>(local.values());
    }

    /**
     * 只返回在线设备（WebSocket 已连接）。
     */
    public List<DeviceInfo> listOnline() {
        return listAll().stream()
            .filter(DeviceInfo::isOnline)
            .collect(Collectors.toList());
    }

    public DeviceInfo find(String deviceId) {
        // 先查本地
        DeviceInfo d = devices.get(deviceId);
        if (d != null) return d;
        // 再从 Redis 查
        try {
            return registry.listAllFromRedis().stream()
                .filter(x -> x.getDeviceId().equals(deviceId))
                .findFirst().orElse(null);
        } catch (Exception e) {
            return null;
        }
    }
}
