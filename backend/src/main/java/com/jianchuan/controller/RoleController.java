package com.jianchuan.controller;

import com.jianchuan.entity.Permission;
import com.jianchuan.entity.Role;
import com.jianchuan.entity.User;
import com.jianchuan.repository.RoleRepository;
import com.jianchuan.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * 角色管理接口
 *
 * <p>仅全局超级管理员可增删改。
 * <p>任何登录用户都能 GET 列表（前端在用户管理页要显示角色名）。
 */
@RestController
@RequestMapping("/roles")
@RequiredArgsConstructor
public class RoleController {

    private final RoleRepository roleRepo;
    private final UserRepository userRepo;

    /** GET /api/roles — 列出所有角色（任何登录用户可拉） */
    @GetMapping
    public Map<String, Object> list(HttpServletRequest req) {
        if (req.getAttribute("currentUser") == null) return fail(401, "未登录");
        return ok(roleRepo.findAll().stream().map(Role::toVO).toList());
    }

    /** POST /api/roles — 创建角色（仅 SUPER_ADMIN） */
    @PostMapping
    public Map<String, Object> create(@RequestBody RoleDTO body, HttpServletRequest req) {
        if (!isSuperAdmin(req)) return fail(403, "权限不足");
        try {
            if (body.code == null || body.code.isBlank()) return fail(-1, "角色代码不能为空");
            if (body.name == null || body.name.isBlank()) return fail(-1, "角色名不能为空");
            if (roleRepo.existsByCode(body.code)) return fail(-1, "角色代码已存在");
            if (roleRepo.existsByName(body.name)) return fail(-1, "角色名已存在");
            validatePermissions(body.permissions);

            Role r = new Role();
            r.setCode(body.code.trim());
            r.setName(body.name.trim());
            r.setDescription(body.description);
            r.setIsSystem(false);
            r.setIsSuperAdmin(false);   // 不允许通过 API 创建全局管理员
            if (body.permissions != null) r.setPermissionList(body.permissions);
            return ok(roleRepo.save(r).toVO());
        } catch (RuntimeException e) {
            return fail(-1, e.getMessage());
        }
    }

    /** PUT /api/roles/{id} — 更新角色（仅 SUPER_ADMIN） */
    @PutMapping("/{id}")
    public Map<String, Object> update(@PathVariable Long id, @RequestBody RoleDTO body, HttpServletRequest req) {
        if (!isSuperAdmin(req)) return fail(403, "权限不足");
        try {
            Role r = roleRepo.findById(id).orElseThrow(() -> new RuntimeException("角色不存在"));
            if (Boolean.TRUE.equals(r.getIsSystem())) {
                // 内置角色：只能改描述和权限点，不能改代码/名称/超管标记
                if (body.description != null) r.setDescription(body.description);
                if (body.permissions != null && !r.getIsSuperAdmin()) {
                    validatePermissions(body.permissions);
                    r.setPermissionList(body.permissions);
                }
            } else {
                if (body.name != null && !body.name.isBlank() && !body.name.equals(r.getName())) {
                    if (roleRepo.existsByName(body.name)) throw new RuntimeException("角色名已存在");
                    r.setName(body.name.trim());
                }
                if (body.description != null) r.setDescription(body.description);
                if (body.permissions != null) {
                    validatePermissions(body.permissions);
                    r.setPermissionList(body.permissions);
                }
            }
            r.setUpdateTime(java.time.LocalDateTime.now());
            return ok(roleRepo.save(r).toVO());
        } catch (RuntimeException e) {
            return fail(-1, e.getMessage());
        }
    }

    /** DELETE /api/roles/{id} — 删除角色（仅 SUPER_ADMIN，内置角色不可删） */
    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable Long id, HttpServletRequest req) {
        if (!isSuperAdmin(req)) return fail(403, "权限不足");
        try {
            Role r = roleRepo.findById(id).orElseThrow(() -> new RuntimeException("角色不存在"));
            if (Boolean.TRUE.equals(r.getIsSystem())) throw new RuntimeException("内置角色不能删除");
            // 检查是否有用户在用
            long usedCount = userRepo.findAll().stream().filter(u -> id.equals(u.getRoleId())).count();
            if (usedCount > 0) throw new RuntimeException("该角色正被 " + usedCount + " 个用户使用，无法删除");
            roleRepo.deleteById(id);
            return ok(Map.of("deleted", id));
        } catch (RuntimeException e) {
            return fail(-1, e.getMessage());
        }
    }

    private boolean isSuperAdmin(HttpServletRequest req) {
        Object u = req.getAttribute("currentUser");
        return u instanceof User && ((User) u).isSuperAdmin();
    }

    private void validatePermissions(List<String> perms) {
        if (perms == null) return;
        List<String> valid = Arrays.asList(Permission.ALL);
        for (String p : perms) {
            if (!valid.contains(p)) throw new RuntimeException("未知权限点: " + p);
        }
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

    @Data public static class RoleDTO {
        public String code;
        public String name;
        public String description;
        public List<String> permissions;
    }
}
