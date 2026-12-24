package com.jianchuan.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web 层配置
 * - 注册 JWT 拦截器（拦除了 /api/auth/** 之外的所有 /api/**）
 * - 全局放行 CORS（开发期方便）
 */
@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {

    private final JwtAuthInterceptor jwtInterceptor;
    private final PermissionInterceptor permissionInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 1. JWT 登录校验
        registry.addInterceptor(jwtInterceptor)
            .addPathPatterns("/**")
            .excludePathPatterns(
                "/auth/login",           // 登录
                "/auth/register",        // 注册
                "/auth/hello",           // 健康检查
                "/system/config",        // 公开系统配置（Login 页未登录时也要拉）
                "/devices/me",
                "/devices",
                "/devices/**",
                "/ws/**"
            );
        // 2. 权限点校验（在 JWT 之后）
        registry.addInterceptor(permissionInterceptor)
            .addPathPatterns("/**")
            .excludePathPatterns(
                "/auth/login", "/auth/register", "/auth/hello",
                "/system/config",
                "/devices/**", "/ws/**"
            );
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
            .allowedOriginPatterns("*")
            .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
            .allowedHeaders("*")
            .allowCredentials(true)
            .maxAge(3600);
    }
}
