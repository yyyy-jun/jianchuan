package com.jianchuan.auth;

import com.jianchuan.entity.User;
import com.jianchuan.repository.UserRepository;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * JWT 登录状态拦截器
 *
 * <p>所有 {@code /api/**} 请求（除了 /api/auth/**）都需要带合法 JWT。
 * 拦截通过后把当前登录用户信息放到 request.setAttribute("currentUser", User对象)，
 * Controller 层直接注入用。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JwtAuthInterceptor implements HandlerInterceptor {

    private final JwtUtil jwtUtil;
    private final UserRepository userRepo;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        // 1. 优先从 Authorization header 读 token
        String token = null;
        String auth = request.getHeader("Authorization");
        if (auth != null && auth.startsWith("Bearer ")) {
            token = auth.substring(7);
        }
        // 2. fallback：URL query 参数 ?token=xxx（用于 <img> / <a> 下载，浏览器没法带 header）
        if (token == null || token.isBlank()) {
            String q = request.getParameter("token");
            if (q != null && !q.isBlank()) token = q;
        }

        if (token != null && !token.isBlank()) {
            Claims claims = jwtUtil.parse(token);
            if (claims != null) {
                final String tokenValue = token;
                Long userId = Long.parseLong(claims.getSubject());
                // 从 DB 查最新状态（确保用户没被禁用）
                userRepo.findById(userId).ifPresent(user -> {
                    request.setAttribute("currentUser", user);
                    request.setAttribute("tokenUser", claims);
                    request.setAttribute("currentToken", tokenValue);
                });
                if (request.getAttribute("currentUser") != null) {
                    return true;
                }
            }
        }
        // 没 Token / Token 无效 → 401
        response.setStatus(401);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":401,\"msg\":\"未登录或登录已过期\"}");
        return false;
    }
}
