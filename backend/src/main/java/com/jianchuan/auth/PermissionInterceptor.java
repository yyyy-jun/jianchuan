package com.jianchuan.auth;

import com.jianchuan.entity.Permission;
import com.jianchuan.entity.User;
import com.jianchuan.service.GroupService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.util.List;

/**
 * 权限点拦截器
 *
 * <p>在 JwtAuthInterceptor 之后执行，从 request attribute 拿到 currentUser，
 * 检查该用户的分组是否包含请求所需的权限点。
 *
 * <p>规则：
 * <ul>
 *   <li>管理员（ADMIN）默认拥有所有权限，跳过校验</li>
 *   <li>普通用户从 user.groupId → group.permissions 取权限集</li>
 *   <li>未分组的用户 permissions 为空，所有受限接口都返回 403</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PermissionInterceptor implements HandlerInterceptor {

    private final GroupService groupService;

    @Override
    public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) throws IOException {
        Object u = req.getAttribute("currentUser");
        if (!(u instanceof User user)) {
            // 没经过 JWT 拦截器（白名单接口），跳过
            return true;
        }
        if (user.isSuperAdmin()) {
            return true;
        }

        String path = req.getRequestURI();
        String method = req.getMethod();
        String requiredPerm = resolveRequiredPermission(path, method);
        if (requiredPerm == null) {
            return true;  // 该路径不需要权限校验
        }

        List<String> perms = groupService.getUserPermissions(user.getId());
        if (perms.contains(requiredPerm)) {
            return true;
        }

        log.warn("[简传] 权限拒绝: user={} path={} required={}", user.getUsername(), path, requiredPerm);
        res.setStatus(HttpServletResponse.SC_FORBIDDEN);
        res.setContentType("application/json;charset=UTF-8");
        res.getWriter().write(String.format(
            "{\"code\":403,\"msg\":\"没有 %s 权限，请联系管理员分配分组\"}", Permission.label(requiredPerm)
        ));
        return false;
    }

    /** 根据请求路径+方法判断需要哪个权限点，返回 null 表示不需要校验 */
    private String resolveRequiredPermission(String path, String method) {
        // 文件上传（聊天/设备间）
        if (path.startsWith("/api/upload/")) return Permission.FILE_UPLOAD;
        // 文件下载（聊天/设备间）：/api/download 无尾斜杠，必须精确匹配，否则权限校验被绕过
        if (path.equals("/api/download") || path.startsWith("/api/download/")) return Permission.FILE_DOWNLOAD;

        // ========== 文件中心 ==========
        if (path.startsWith("/api/files/upload")) return Permission.FC_UPLOAD;
        if (path.startsWith("/api/files/download/")) return Permission.FC_DOWNLOAD;
        if (path.matches("/api/files/\\d+/share")) return Permission.FC_SHARE;
        // DELETE /api/files/{id} 或 DELETE /api/files/{id}/shares/{uid} → 取消分享也算 delete
        if ("DELETE".equals(method) && path.matches("/api/files/\\d+.*")) return Permission.FC_DELETE;

        // 用户/分组管理 - controller 内部已校验 ADMIN，这里不再重复
        return null;
    }
}
