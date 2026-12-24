package com.jianchuan.controller;

import com.jianchuan.entity.User;
import com.jianchuan.repository.UserRepository;
import com.jianchuan.service.OnlineUserService;
import com.jianchuan.service.SystemConfigService;
import com.jianchuan.service.UserService;
import com.jianchuan.service.MessageRouterService;
import com.jianchuan.websocket.ChatWebSocketHandler;
import jakarta.servlet.http.HttpServletRequest;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

/**
 * 认证接口（登录/注册/在线用户）
 */
@Slf4j
@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
public class AuthController {

    private final UserService userService;
    private final UserRepository userRepo;
    private final OnlineUserService onlineService;
    private final MessageRouterService messageRouter;
    private final SystemConfigService systemConfig;
    private final ChatWebSocketHandler wsHandler;

    @GetMapping("/hello")
    public Map<String, Object> hello() {
        return Map.of("ok", true, "msg", "简传认证服务正常");
    }

    /**
     * POST /api/auth/login
     * 登录成功后把用户写入在线列表（Redis）
     */
    @PostMapping("/login")
    public Map<String, Object> login(@RequestBody LoginDTO body, HttpServletRequest request) {
        String clientIp = request.getRemoteAddr();
        try {
            Map<String, Object> result = userService.login(body.username, body.password, clientIp);
            User user = userRepo.findByUsername(body.username).orElse(null);
            if (user != null) {
                onlineService.register(user, clientIp);
                // 单端在线：登记最新 token，并把该账号此前在线的端（桌面端 / 浏览器）顶下线
                Object token = result.get("token");
                wsHandler.onUserLogin(user.getId(), token == null ? null : String.valueOf(token));
            }
            return ok(result);
        } catch (RuntimeException e) {
            return fail(e.getMessage());
        }
    }

    @PostMapping("/register")
    public Map<String, Object> register(@RequestBody RegisterDTO body) {
        if (!systemConfig.isRegisterEnabled()) {
            return fail("当前未开放注册，请联系管理员创建账号");
        }
        try {
            return ok(userService.register(body.username, body.password, body.nickname, User.Role.USER));
        } catch (RuntimeException e) {
            return fail(e.getMessage());
        }
    }

    /**
     * GET /api/auth/me —— 当前登录用户 + 自动心跳续期
     * 前端每 15s 调一次这个 → 60s TTL 永远不会过期
     */
    @GetMapping("/me")
    public Map<String, Object> me(HttpServletRequest request) {
        User user = (User) request.getAttribute("currentUser");
        if (user == null) return fail(401, "未登录");
        onlineService.heartbeat(user, request.getRemoteAddr());
        return ok(user.toVO());
    }

    /**
     * GET /api/auth/online-users —— 实时在线用户列表
     * 前端轮询这个就能看到谁上线/下线
     */
    @GetMapping("/online-users")
    public Map<String, Object> online(HttpServletRequest request) {
        if (request.getAttribute("currentUser") == null) return fail(401, "未登录");
        return ok(onlineService.listOnline());
    }

    /**
     * POST /api/auth/logout —— 主动下线
     */
    @PostMapping("/logout")
    public Map<String, Object> logout(HttpServletRequest request) {
        User user = (User) request.getAttribute("currentUser");
        if (user != null) {
            onlineService.logout(user.getId());
            Object token = request.getAttribute("currentToken");
            wsHandler.onUserLogout(user.getId(), token == null ? null : String.valueOf(token));
        }
        return ok(Map.of("loggedOut", true));
    }

    /**
     * GET /api/auth/offline-messages —— 拉取自己的离线消息
     * 客户端首次连接 WebSocket 成功后立即调这个。
     */
    @GetMapping("/offline-messages")
    public Map<String, Object> offline(HttpServletRequest request) {
        User user = (User) request.getAttribute("currentUser");
        if (user == null) return fail(401, "未登录");
        return ok(messageRouter.pullOffline(String.valueOf(user.getId())));
    }

    /**
     * PUT /api/auth/profile —— 修改当前登录用户自己的昵称（显示名称）
     * 任何已登录用户都能改自己的；改完同步刷新 Redis 在线列表里的昵称。
     */
    @PutMapping("/profile")
    public Map<String, Object> updateProfile(@RequestBody ProfileDTO body, HttpServletRequest request) {
        User user = (User) request.getAttribute("currentUser");
        if (user == null) return fail(401, "未登录");
        try {
            User.UserVO vo = userService.updateNickname(user.getId(), body.getNickname());
            userRepo.findById(user.getId()).ifPresent(u -> onlineService.heartbeat(u, request.getRemoteAddr()));
            return ok(vo);
        } catch (RuntimeException e) {
            return fail(e.getMessage());
        }
    }

    /**
     * PUT /api/auth/password —— 修改当前登录用户自己的密码（需校验原密码）
     */
    @PutMapping("/password")
    public Map<String, Object> changePassword(@RequestBody PasswordDTO body, HttpServletRequest request) {
        User user = (User) request.getAttribute("currentUser");
        if (user == null) return fail(401, "未登录");
        try {
            userService.changePassword(user.getId(), body.getOldPassword(), body.getNewPassword());
            return ok(Map.of("changed", true));
        } catch (RuntimeException e) {
            return fail(e.getMessage());
        }
    }

    // ========== 响应工具 ==========
    private Map<String, Object> ok(Object data) {
        Map<String, Object> r = new HashMap<>();
        r.put("code", 0);
        r.put("data", data);
        return r;
    }
    private Map<String, Object> fail(String msg) { return fail(-1, msg); }
    private Map<String, Object> fail(int code, String msg) {
        Map<String, Object> r = new HashMap<>();
        r.put("code", code);
        r.put("msg", msg);
        return r;
    }

    // ========== DTO ==========
    @Data public static class LoginDTO { private String username; private String password; }
    @Data public static class RegisterDTO { private String username; private String password; private String nickname; }
    @Data public static class ProfileDTO { private String nickname; }
    @Data public static class PasswordDTO { private String oldPassword; private String newPassword; }
}
