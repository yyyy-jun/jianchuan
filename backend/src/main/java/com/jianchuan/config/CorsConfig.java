package com.jianchuan.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

/**
 * CORS 跨域配置
 *
 * <p>前端 Vue（端口 5173）和后端 Spring Boot（端口 8080）不同源，
 * 浏览器会拦截跨域请求。这里放开所有来源，局域网内用够用。
 *
 * <p>生产环境建议收窄到具体 IP，但局域网工具无需多虑。
 *
 * @author 简传开发
 */
@Configuration
public class CorsConfig {

    @Bean
    public CorsFilter corsFilter() {
        CorsConfiguration config = new CorsConfiguration();
        // 允许任何来源（局域网场景放开即可）
        config.addAllowedOriginPattern("*");
        // 允许任何请求头
        config.addAllowedHeader("*");
        // 允许任何 HTTP 方法
        config.addAllowedMethod("*");
        // 允许携带 Cookie（WebSocket 握手时需要）
        config.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return new CorsFilter(source);
    }
}
