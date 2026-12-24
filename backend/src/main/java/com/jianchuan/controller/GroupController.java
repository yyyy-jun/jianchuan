package com.jianchuan.controller;

import com.jianchuan.entity.Group;
import com.jianchuan.entity.Permission;
import com.jianchuan.entity.User;
import com.jianchuan.repository.GroupRepository;
import com.jianchuan.repository.UserRepository;
import com.jianchuan.service.GroupService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 分组管理接口
 *
 * <p>查询接口对所有登录用户开放（聊天页侧边栏要用）
 * <p>增删改分组 — 仅 SUPER_ADMIN
 * <p>设置分组管理员 / 成员管理 — SUPER_ADMIN 或 该组分组管理员
 */
@RestController
@RequestMapping("/groups")
@RequiredArgsConstructor
public class GroupController {

    private final GroupService groupService;
    private final GroupRepository groupRepo;
    private final UserRepository userRepo;

    /** GET /api/groups — 列出所有分组（含权限点、分组管理员名） */
    @GetMapping
    public Map<String, Object> list() {
        return ok(groupService.list());
    }

    /** GET /api/groups/permissions — 列出所有可用权限点 */
    @GetMapping("/permissions")
    public Map<String, Object> permissions() {
        List<Map<String, String>> list = Arrays.stream(Permission.ALL)
            .map(p -> {
                Map<String, String> m = new HashMap<>();
                m.put("value", p);
                m.put("label", Permission.label(p));
                return m;
            })
            .collect(Collectors.toList());
        return ok(list);
    }

    /** GET /api/groups/my-permissions — 当前登录用户拥有的权限点列表 */
    @GetMapping("/my-permissions")
    public Map<String, Object> myPermissions(HttpServletRequest req) {
        Object u = req.getAttribute("currentUser");
        if (!(u instanceof User user)) return fail(401, "未登录");
        return ok(groupService.getUserPermissions(user.getId()));
    }

    /** GET /api/groups/{id}/members — 列出某分组的成员 */
    @GetMapping("/{id}/members")
    public Map<String, Object> members(@PathVariable Long id, HttpServletRequest req) {
        if (req.getAttribute("currentUser") == null) return fail(401, "未登录");
        List<User.UserVO> members = userRepo.findAll().stream()
            .filter(u -> id.equals(u.getGroupId()))
            .map(User::toVO)
            .toList();
        return ok(members);
    }

    /** POST /api/groups — 创建分组（仅 SUPER_ADMIN） */
    @PostMapping
    public Map<String, Object> create(@RequestBody GroupDTO body, HttpServletRequest req) {
        if (!isSuperAdmin(req)) return fail(403, "权限不足");
        try {
            return ok(groupService.create(body.name, body.description, body.permissions));
        } catch (RuntimeException e) {
            return fail(-1, e.getMessage());
        }
    }

    /** PUT /api/groups/{id} — 更新分组（仅 SUPER_ADMIN） */
    @PutMapping("/{id}")
    public Map<String, Object> update(@PathVariable Long id, @RequestBody GroupDTO body, HttpServletRequest req) {
        if (!isSuperAdmin(req)) return fail(403, "权限不足");
        try {
            return ok(groupService.update(id, body.name, body.description, body.permissions));
        } catch (RuntimeException e) {
            return fail(-1, e.getMessage());
        }
    }

    /** DELETE /api/groups/{id} — 删除分组（仅 SUPER_ADMIN） */
    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable Long id, HttpServletRequest req) {
        if (!isSuperAdmin(req)) return fail(403, "权限不足");
        try {
            groupService.delete(id);
            return ok(Map.of("deleted", id));
        } catch (RuntimeException e) {
            return fail(-1, e.getMessage());
        }
    }

    /** PUT /api/groups/{id}/admin — 设置分组管理员（仅 SUPER_ADMIN） */
    @PutMapping("/{id}/admin")
    public Map<String, Object> setAdmin(@PathVariable Long id, @RequestBody AdminDTO body, HttpServletRequest req) {
        if (!isSuperAdmin(req)) return fail(403, "权限不足");
        try {
            Group g = groupRepo.findById(id).orElseThrow(() -> new RuntimeException("分组不存在"));
            if (body.adminUserId != null) {
                // 校验用户存在
                userRepo.findById(body.adminUserId).orElseThrow(() -> new RuntimeException("用户不存在"));
            }
            g.setAdminUserId(body.adminUserId);
            g.setUpdateTime(java.time.LocalDateTime.now());
            return ok(groupRepo.save(g).toVO());
        } catch (RuntimeException e) {
            return fail(-1, e.getMessage());
        }
    }

    /** POST /api/groups/{id}/members — 把用户拉进本组（SUPER_ADMIN 或 本组分组管理员） */
    @PostMapping("/{id}/members")
    public Map<String, Object> addMember(@PathVariable Long id, @RequestBody MemberDTO body, HttpServletRequest req) {
        if (!canManageThisGroup(req, id)) return fail(403, "权限不足（仅超管或本组分组管理员）");
        try {
            User u = userRepo.findById(body.userId).orElseThrow(() -> new RuntimeException("用户不存在"));
            u.setGroupId(id);
            return ok(userRepo.save(u).toVO());
        } catch (RuntimeException e) {
            return fail(-1, e.getMessage());
        }
    }

    /** DELETE /api/groups/{id}/members/{userId} — 把用户从本组移除（变为未分组） */
    @DeleteMapping("/{id}/members/{userId}")
    public Map<String, Object> removeMember(@PathVariable Long id, @PathVariable Long userId, HttpServletRequest req) {
        if (!canManageThisGroup(req, id)) return fail(403, "权限不足（仅超管或本组分组管理员）");
        try {
            User u = userRepo.findById(userId).orElseThrow(() -> new RuntimeException("用户不存在"));
            if (!id.equals(u.getGroupId())) return fail(-1, "该用户不在本组");
            u.setGroupId(null);
            userRepo.save(u);
            return ok(Map.of("removed", userId));
        } catch (RuntimeException e) {
            return fail(-1, e.getMessage());
        }
    }

    // ========== 权限工具 ==========

    private boolean isSuperAdmin(HttpServletRequest req) {
        Object u = req.getAttribute("currentUser");
        return u instanceof User && ((User) u).isSuperAdmin();
    }

    /** 当前用户能否管理该分组：超管 or 该组分组管理员 */
    private boolean canManageThisGroup(HttpServletRequest req, Long groupId) {
        Object u = req.getAttribute("currentUser");
        if (!(u instanceof User user)) return false;
        if (user.isSuperAdmin()) return true;
        return groupRepo.findById(groupId)
            .map(g -> Objects.equals(g.getAdminUserId(), user.getId()))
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

    @Data public static class GroupDTO {
        public String name;
        public String description;
        public List<String> permissions;
    }
    @Data public static class AdminDTO { public Long adminUserId; }
    @Data public static class MemberDTO { public Long userId; }
}
