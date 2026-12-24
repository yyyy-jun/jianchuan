package com.jianchuan.service;

import com.jianchuan.entity.User;
import com.jianchuan.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 在线用户管理（Redis 实现）
 *
 * <h3>Redis Key 设计</h3>
 * <pre>
 *   Hash:  jianchuan:online:user:{userId}   单个在线用户详情
 *   Set:   jianchuan:online-users           所有在线用户 ID 集合
 *   TTL:   60 秒 —— 超过 60s 没心跳 = 离线
 *
 *   每次前端调 /auth/me（或带 Token 的任何 API）都自动续期
 *   兜底：浏览器 / 后端关闭 → TTL 自然过期 → 自动清理
 * </pre>
 *
 * <h3>为什么不用 JWT 过期？</h3>
 * JWT Token 有效期 7 天，不能实时反映在线/离线。
 * Redis TTL 秒级，前端每 15s 轮询一次 /auth/me 就能续期，
 * 关掉浏览器 60s 内就自动从在线列表消失。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OnlineUserService {

    private final StringRedisTemplate redis;
    private final UserRepository userRepo;

    public static final String ONLINE_SET   = "jianchuan:online-users";
    public static final String USER_HASH_PREFIX = "jianchuan:online:user:";
    private static final Duration TTL = Duration.ofSeconds(60);

    /**
     * 登录成功后注册在线（首次）。
     */
    public void register(User user, String clientIp) {
        saveOnlineUser(user, clientIp);
    }

    /**
     * 每台带 Token 的 API 请求都会调这个 —— 续期心跳。
     */
    public void heartbeat(User user, String clientIp) {
        saveOnlineUser(user, clientIp);
    }

    /**
     * 主动登出（前端点"退出登录"）。
     */
    public void logout(Long userId) {
        redis.opsForSet().remove(ONLINE_SET, String.valueOf(userId));
        redis.delete(USER_HASH_PREFIX + userId);
        log.info("[简传] 用户 {} 已下线（主动）", userId);
    }

    /**
     * 拉取所有在线用户。
     * 返回的是完整的 UserVO 列表（剔除密码）。
     */
    public List<Map<String, Object>> listOnline() {
        Set<String> ids;
        try {
            ids = redis.opsForSet().members(ONLINE_SET);
        } catch (Exception e) {
            log.warn("[简传] Redis 不可用，返回空在线列表");
            return Collections.emptyList();
        }
        if (ids == null || ids.isEmpty()) return Collections.emptyList();

        List<Map<String, Object>> result = new ArrayList<>();
        for (String idStr : ids) {
            Map<Object, Object> hash = redis.opsForHash().entries(USER_HASH_PREFIX + idStr);
            if (hash != null && !hash.isEmpty()) {
                Map<String, Object> u = new LinkedHashMap<>();
                Long userId = Long.parseLong(idStr);
                u.put("userId", userId);
                u.put("username", hash.getOrDefault("username", ""));
                u.put("nickname", hash.getOrDefault("nickname", ""));
                u.put("role", hash.getOrDefault("role", "USER"));
                u.put("lastLoginIp", hash.getOrDefault("ip", ""));
                u.put("lastSeen", Long.parseLong(hash.getOrDefault("lastSeen", "0").toString()));
                // 从 DB 拿 groupId（Redis hash 不存，避免管理员改分组后需要重新登录才生效）
                userRepo.findById(userId).ifPresent(user -> u.put("groupId", user.getGroupId()));
                result.add(u);
            }
        }
        return result;
    }

    /**
     * 每 30s 清理一次过期 Key（兜底，防止 Redis Set 里残留孤儿 ID）。
     */
    @Scheduled(fixedDelay = 30_000)
    public void cleanupExpired() {
        try {
            Set<String> ids = redis.opsForSet().members(ONLINE_SET);
            if (ids == null) return;
            for (String id : ids) {
                Long ttl = redis.getExpire(USER_HASH_PREFIX + id);
                if (ttl == null || ttl <= 0) {
                    redis.opsForSet().remove(ONLINE_SET, id);
                }
            }
        } catch (Exception ignored) {}
    }

    private void saveOnlineUser(User user, String clientIp) {
        String idStr = String.valueOf(user.getId());
        // Set
        redis.opsForSet().add(ONLINE_SET, idStr);
        redis.expire(ONLINE_SET, TTL);
        // Hash
        Map<String, String> fields = new HashMap<>();
        fields.put("username", user.getUsername());
        fields.put("nickname", user.getNickname() == null ? "" : user.getNickname());
        fields.put("role", user.getRole().name());
        fields.put("ip", clientIp == null ? "" : clientIp);
        fields.put("lastSeen", String.valueOf(System.currentTimeMillis()));
        redis.opsForHash().putAll(USER_HASH_PREFIX + idStr, fields);
        redis.expire(USER_HASH_PREFIX + idStr, TTL);
    }
}
