package com.jianchuan.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * 系统全局配置（存 Redis）
 *
 * <p>目前只有一个开关：
 * <ul>
 *   <li>registerEnabled — 是否开放自助注册。false 时前端隐藏"注册" Tab，后端 /auth/register 也直接拒绝。</li>
 * </ul>
 *
 * <p>为什么用 Redis 而不是建表？
 * <ul>
 *   <li>配置项少、读写频繁、不需要事务</li>
 *   <li>项目已经用了 Redis，零成本</li>
 *   <li>持久化：Redis 默认有 RDB 快照，重启不丢</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SystemConfigService {

    private static final String KEY_REGISTER_ENABLED = "jianchuan:config:registerEnabled";

    private final StringRedisTemplate redis;

    /** 是否开放注册（默认 true） */
    public boolean isRegisterEnabled() {
        try {
            String v = redis.opsForValue().get(KEY_REGISTER_ENABLED);
            // 没设过 → 默认 true（保持向后兼容）
            return v == null || "1".equals(v) || "true".equalsIgnoreCase(v);
        } catch (Exception e) {
            log.warn("[简传] Redis 不可用，registerEnabled 默认 true");
            return true;
        }
    }

    /** 设置注册开关 */
    public void setRegisterEnabled(boolean enabled) {
        try {
            redis.opsForValue().set(KEY_REGISTER_ENABLED, enabled ? "1" : "0");
            log.info("[简传] 注册开关已切换: {}", enabled);
        } catch (Exception e) {
            throw new RuntimeException("保存配置失败: " + e.getMessage());
        }
    }
}
