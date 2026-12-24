package com.jianchuan.controller;

import com.jianchuan.entity.Group;
import com.jianchuan.entity.Role;
import com.jianchuan.entity.User;
import com.jianchuan.repository.GroupRepository;
import com.jianchuan.repository.RoleRepository;
import com.jianchuan.service.GroupService;
import com.jianchuan.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 用户管理接口
 *
 * <p>权限规则：
 * <ul>
 *   <li>列出/新建/编辑/删除用户 — 仅 SUPER_ADMIN</li>
 *   <li>改用户角色 — 仅 SUPER_ADMIN</li>
 *   <li>重置密码 — SUPER_ADMIN 或 本组分组管理员</li>
 *   <li>简易用户列表 — 任何登录用户</li>
 * </ul>
 */
@RestController
@RequestMapping("/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final GroupService groupService;
    private final RoleRepository roleRepo;
    private final GroupRepository groupRepo;

    /** GET /api/users — 列出所有用户（仅 SUPER_ADMIN） */
    @GetMapping
    public Map<String, Object> list(HttpServletRequest req) {
        if (!isSuperAdmin(req)) return fail(403, "只有超级管理员能查看用户列表");
        return ok(userService.list());
    }

    /** GET /api/users/simple — 简易用户列表（任何登录用户都能拉，分享文件用） */
    @GetMapping("/simple")
    public Map<String, Object> simpleList(HttpServletRequest req) {
        if (req.getAttribute("currentUser") == null) return fail(401, "未登录");
        return ok(userService.list().stream()
            .map(u -> {
                Map<String, Object> m = new HashMap<>();
                m.put("id", u.getId());
                m.put("username", u.getUsername());
                m.put("nickname", u.getNickname());
                m.put("status", u.getStatus());
                m.put("groupId", u.getGroupId());
                return m;
            })
            .toList());
    }

    /** POST /api/users — 管理员创建用户 */
    @PostMapping
    public Map<String, Object> create(@RequestBody CreateDTO body, HttpServletRequest req) {
        if (!isSuperAdmin(req)) return fail(403, "权限不足");
        try {
            Long roleId = body.roleId;
            if (roleId == null) {
                // 默认分配 USER 角色
                roleId = roleRepo.findByCode("USER").map(Role::getId).orElse(null);
            }
            return ok(userService.createByAdmin(body.username, body.password, body.nickname, body.groupId, roleId));
        } catch (RuntimeException e) {
            return fail(-1, e.getMessage());
        }
    }

    /** PUT /api/users/{id} — 改昵称/状态 */
    @PutMapping("/{id}")
    public Map<String, Object> update(@PathVariable Long id, @RequestBody UpdateDTO body, HttpServletRequest req) {
        if (!isSuperAdmin(req)) return fail(403, "权限不足");
        return ok(userService.update(id, body.nickname, body.status));
    }

    /** PUT /api/users/{id}/status — 启用/禁用 */
    @PutMapping("/{id}/status")
    public Map<String, Object> status(@PathVariable Long id, @RequestBody StatusDTO body, HttpServletRequest req) {
        if (!isSuperAdmin(req)) return fail(403, "权限不足");
        return ok(userService.updateStatus(id, body.status));
    }

    /** PUT /api/users/{id}/role — 修改用户角色（仅 SUPER_ADMIN） */
    @PutMapping("/{id}/role")
    public Map<String, Object> setRole(@PathVariable Long id, @RequestBody RoleDTO body, HttpServletRequest req) {
        if (!isSuperAdmin(req)) return fail(403, "权限不足");
        try {
            if (body.roleId == null) return fail(-1, "roleId 不能为空");
            if (!roleRepo.existsById(body.roleId)) return fail(-1, "角色不存在");
            return ok(userService.setRole(id, body.roleId));
        } catch (RuntimeException e) {
            return fail(-1, e.getMessage());
        }
    }

    /**
     * PUT /api/users/{id}/password — 重置密码
     * 允许：SUPER_ADMIN 或 该用户所在分组的分组管理员
     */
    @PutMapping("/{id}/password")
    public Map<String, Object> resetPwd(@PathVariable Long id, @RequestBody PasswordDTO body, HttpServletRequest req) {
        User current = currentUser(req);
        if (current == null) return fail(401, "未登录");
        try {
            User target = userService.list().stream()
                .filter(u -> Objects.equals(u.getId(), id)).findFirst()
                .map(vo -> {
                    User u = new User();
                    u.setId(vo.getId());
                    u.setGroupId(vo.getGroupId());
                    return u;
                })
                .orElseThrow(() -> new RuntimeException("用户不存在"));

            if (!canManageUserPassword(current, target)) {
                return fail(403, "权限不足（仅超级管理员或本组分组管理员可重置）");
            }
            return ok(userService.resetPassword(id, body.password));
        } catch (RuntimeException e) {
            return fail(-1, e.getMessage());
        }
    }

    /** DELETE /api/users/{id} */
    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable Long id, HttpServletRequest req) {
        if (!isSuperAdmin(req)) return fail(403, "权限不足");
        try {
            userService.delete(id);
            return ok(Map.of("deleted", id));
        } catch (RuntimeException e) {
            return fail(-1, e.getMessage());
        }
    }

    /** PUT /api/users/{id}/group — 给用户设置分组 */
    @PutMapping("/{id}/group")
    public Map<String, Object> setGroup(@PathVariable Long id, @RequestBody GroupDTO body, HttpServletRequest req) {
        if (!isSuperAdmin(req)) return fail(403, "权限不足");
        try {
            return ok(groupService.assignUserGroup(id, body.groupId));
        } catch (RuntimeException e) {
            return fail(-1, e.getMessage());
        }
    }

    // ========== 权限工具 ==========

    private boolean isSuperAdmin(HttpServletRequest req) {
        Object u = req.getAttribute("currentUser");
        return u instanceof User && ((User) u).isSuperAdmin();
    }

    private User currentUser(HttpServletRequest req) {
        Object u = req.getAttribute("currentUser");
        return u instanceof User ? (User) u : null;
    }

    /** 判断 current 是否能重置 target 的密码 */
    private boolean canManageUserPassword(User current, User target) {
        if (current.isSuperAdmin()) return true;
        // 必须是同组，且 current 是该组分组管理员
        if (target.getGroupId() == null) return false;
        if (!Objects.equals(current.getGroupId(), target.getGroupId())) return false;
        return groupRepo.findById(target.getGroupId())
            .map(g -> Objects.equals(g.getAdminUserId(), current.getId()))
            .orElse(false);
    }

    private Map<String, Object> ok(Object data) {
        Map<String, Object> r = new HashMap<>();
        r.put("code", 0);
        r.put("data", data);
        return r;
    }
    private Map<String, Object> fail(int code, String msg) {
        Map<String, Object> r = new HashMap<>();
        r.put("code", code);
        r.put("msg", msg);
        return r;
    }

    @Data public static class UpdateDTO { public String nickname; public Integer status; }
    @Data public static class StatusDTO { public Integer status; }
    @Data public static class PasswordDTO { public String password; }
    @Data public static class GroupDTO { public Long groupId; }
    @Data public static class RoleDTO { public Long roleId; }
    @Data public static class CreateDTO {
        public String username;
        public String password;
        public String nickname;
        public Long groupId;
        public Long roleId;
    }
}
