package com.jianchuan;

import com.jianchuan.entity.Group;
import com.jianchuan.entity.Permission;
import com.jianchuan.entity.Role;
import com.jianchuan.entity.User;
import com.jianchuan.repository.GroupRepository;
import com.jianchuan.repository.RoleRepository;
import com.jianchuan.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.Arrays;

/**
 * 应用启动时自动初始化数据：
 * <ol>
 *   <li>内置三个 Role：SUPER_ADMIN / GROUP_ADMIN / USER</li>
 *   <li>默认分组（基础权限）</li>
 *   <li>admin 账号（分配 SUPER_ADMIN）</li>
 *   <li>把旧 User.role 枚举（USER/ADMIN）迁移到 roleId</li>
 *   <li>把所有未分组用户加入默认分组</li>
 * </ol>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DataInitializer implements CommandLineRunner {

    private final UserRepository userRepo;
    private final GroupRepository groupRepo;
    private final RoleRepository roleRepo;
    private final BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder();

    @Override
    public void run(String... args) {
        // ========== 1. 内置角色 ==========
        Role superAdmin = ensureRole("SUPER_ADMIN", "超级管理员", "拥有系统全部权限", true, null);
        ensureRole("GROUP_ADMIN", "分组管理员", "可配合 Group.adminUserId 管理本组成员", false, null);
        Role normalUser = ensureRole("USER", "普通用户", "权限由所在分组决定", false, null);

        // ========== 2. 默认分组 ==========
        Group defaultGroup;
        if (!groupRepo.existsByName("默认分组")) {
            defaultGroup = new Group();
            defaultGroup.setName("默认分组");
            defaultGroup.setDescription("系统自动创建的默认分组，拥有基础权限");
            defaultGroup.setPermissionList(Arrays.asList(
                Permission.CHAT_SEND, Permission.FILE_UPLOAD, Permission.FILE_DOWNLOAD
            ));
            defaultGroup = groupRepo.save(defaultGroup);
            log.info("[简传] 已创建默认分组");
        } else {
            defaultGroup = groupRepo.findAll().stream()
                .filter(g -> "默认分组".equals(g.getName()))
                .findFirst().orElse(null);
        }

        // ========== 3. admin 账号 ==========
        if (!userRepo.existsByUsername("admin")) {
            User admin = new User();
            admin.setUsername("admin");
            admin.setPassword(bcrypt.encode("admin123"));
            admin.setNickname("管理员");
            admin.setRole(User.Role.ADMIN);   // 旧字段，下一步会被迁移
            admin.setRoleId(superAdmin.getId());
            userRepo.save(admin);
            log.info("[简传] 已初始化 admin 账号（admin / admin123）");
        }

        // ========== 4. 迁移旧用户：role 枚举 → roleId ==========
        // 旧 role=ADMIN → SUPER_ADMIN；旧 role=USER（或 null）→ USER
        final Long superAdminId = superAdmin.getId();
        final Long normalUserId = normalUser.getId();
        userRepo.findAll().stream()
            .filter(u -> u.getRoleId() == null)
            .forEach(u -> {
                boolean wasAdmin = u.getRole() == User.Role.ADMIN;
                u.setRoleId(wasAdmin ? superAdminId : normalUserId);
                userRepo.save(u);
                log.info("[简传] 用户 {} 角色迁移: {} → roleId={}",
                    u.getUsername(), u.getRole(), u.getRoleId());
            });

        // ========== 5. 把所有未分组用户加入默认分组 ==========
        // （包括 admin，admin 已经是 SUPER_ADMIN，加入默认分组也无影响）
        if (defaultGroup != null) {
            final Long defaultGroupId = defaultGroup.getId();
            userRepo.findAll().stream()
                .filter(u -> u.getGroupId() == null)
                .forEach(u -> {
                    u.setGroupId(defaultGroupId);
                    userRepo.save(u);
                    log.info("[简传] 用户 {} 自动加入默认分组", u.getUsername());
                });
        }
    }

    /** 确保角色存在。已存在则跳过。 */
    private Role ensureRole(String code, String name, String desc, boolean isSuperAdmin, String perms) {
        return roleRepo.findByCode(code).orElseGet(() -> {
            Role r = new Role();
            r.setCode(code);
            r.setName(name);
            r.setDescription(desc);
            r.setIsSystem(true);
            r.setIsSuperAdmin(isSuperAdmin);
            if (perms != null) r.setPermissions(perms);
            Role saved = roleRepo.save(r);
            log.info("[简传] 已创建内置角色: {}", code);
            return saved;
        });
    }
}
