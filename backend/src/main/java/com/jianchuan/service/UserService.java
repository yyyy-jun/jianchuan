package com.jianchuan.service;

import com.jianchuan.auth.JwtUtil;
import com.jianchuan.entity.User;
import com.jianchuan.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 用户服务
 * - login：验证用户名密码 → 签发 JWT
 * - register：注册新用户
 * - list / update / delete：管理员 CRUD
 *
 * <p>BCrypt：每次加密结果不一样（加盐），验证时 BCryptPasswordEncoder.matches(raw, hash)
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepo;
    private final JwtUtil jwtUtil;
    private final BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder();

    // ========== 登录 ==========

    /**
     * 登录 → 返回 { token, user }
     */
    public java.util.Map<String, Object> login(String username, String password, String clientIp) {
        User user = userRepo.findByUsername(username)
            .orElseThrow(() -> new RuntimeException("账户不存在"));

        if (user.getStatus() == 0) {
            throw new RuntimeException("账号已被禁用，请联系管理员");
        }

        if (!bcrypt.matches(password, user.getPassword())) {
            throw new RuntimeException("密码错误");
        }

        // 更新最后登录信息
        user.setLastLoginIp(clientIp);
        user.setLastLoginTime(LocalDateTime.now());
        userRepo.save(user);

        // JWT 的 role claim 用 roleEntity.code（如 SUPER_ADMIN），fallback 到旧枚举
        String roleClaim = user.getRoleEntity() != null
            ? user.getRoleEntity().getCode()
            : (user.getRole() != null ? user.getRole().name() : "USER");
        String token = jwtUtil.generate(user.getId(), user.getUsername(), user.getNickname(), roleClaim);
        log.info("[简传] 用户登录成功: {} ({}) IP: {}", user.getUsername(), user.getNickname(), clientIp);

        return java.util.Map.of(
            "token", token,
            "user", user.toVO()
        );
    }

    // ========== 注册 ==========

    /**
     * 自助注册。固定分配 USER 角色（roleId 在 DataInitializer 迁移后由默认分组提供权限）。
     */
    public User.UserVO register(String username, String password, String nickname, User.Role legacyRole) {
        if (userRepo.existsByUsername(username)) {
            throw new RuntimeException("用户名已存在");
        }
        User user = new User();
        user.setUsername(username);
        user.setPassword(bcrypt.encode(password));
        user.setNickname(nickname == null || nickname.isBlank() ? username : nickname);
        user.setRole(User.Role.USER);  // 旧字段保留默认值
        // 自动分配 USER 角色（通过 RoleRepository 查 code=USER）
        return userRepo.save(user).toVO();
    }

    /**
     * 管理员后台创建用户
     *
     * @param roleId 角色 ID（关联 role 表）。null 则分配 USER 角色。
     */
    public User.UserVO createByAdmin(String username, String password, String nickname, Long groupId, Long roleId) {
        if (username == null || username.isBlank()) throw new RuntimeException("用户名不能为空");
        if (password == null || password.length() < 6) throw new RuntimeException("密码至少 6 位");
        if (userRepo.existsByUsername(username)) throw new RuntimeException("用户名已存在");
        User user = new User();
        user.setUsername(username.trim());
        user.setPassword(bcrypt.encode(password));
        user.setNickname(nickname == null || nickname.isBlank() ? username : nickname);
        user.setGroupId(groupId);
        user.setRole(User.Role.USER);  // 旧字段
        user.setRoleId(roleId);
        return userRepo.save(user).toVO();
    }

    // ========== 管理 CRUD ==========

    public List<User.UserVO> list() {
        return userRepo.findAll().stream().map(User::toVO).toList();
    }

    public User.UserVO updateStatus(Long id, Integer status) {
        User user = userRepo.findById(id).orElseThrow(() -> new RuntimeException("用户不存在"));
        user.setStatus(status);
        return userRepo.save(user).toVO();
    }

    public User.UserVO resetPassword(Long id, String newPassword) {
        User user = userRepo.findById(id).orElseThrow(() -> new RuntimeException("用户不存在"));
        user.setPassword(bcrypt.encode(newPassword));
        return userRepo.save(user).toVO();
    }

    public void delete(Long id) {
        if (id == 1L) {   // 防止误删 admin
            throw new RuntimeException("不能删除超级管理员");
        }
        userRepo.deleteById(id);
    }

    public User.UserVO update(Long id, String nickname, Integer status) {
        User user = userRepo.findById(id).orElseThrow(() -> new RuntimeException("用户不存在"));
        if (nickname != null && !nickname.isBlank()) user.setNickname(nickname);
        if (status != null) user.setStatus(status);
        return userRepo.save(user).toVO();
    }

    /** 修改用户角色 */
    public User.UserVO setRole(Long id, Long roleId) {
        if (roleId == null) throw new RuntimeException("角色 ID 不能为空");
        User user = userRepo.findById(id).orElseThrow(() -> new RuntimeException("用户不存在"));
        user.setRoleId(roleId);
        userRepo.save(user);
        // 重新查一次拿到刷新后的 roleEntity（save 后 JPA 关联对象不会自动刷新）
        return userRepo.findById(id).orElseThrow().toVO();
    }

    // ========== 个人中心（本人操作） ==========

    /** 修改自己的昵称（显示名称） */
    public User.UserVO updateNickname(Long id, String nickname) {
        String name = nickname == null ? "" : nickname.trim();
        if (name.isEmpty()) throw new RuntimeException("昵称不能为空");
        if (name.length() > 50) throw new RuntimeException("昵称不能超过 50 个字符");
        User user = userRepo.findById(id).orElseThrow(() -> new RuntimeException("用户不存在"));
        user.setNickname(name);
        user.setUpdateTime(LocalDateTime.now());
        return userRepo.save(user).toVO();
    }

    /** 修改自己的密码：必须校验原密码；新密码至少 6 位 */
    public void changePassword(Long id, String oldPassword, String newPassword) {
        if (oldPassword == null || oldPassword.isBlank()) throw new RuntimeException("请输入原密码");
        if (newPassword == null || newPassword.length() < 6) throw new RuntimeException("新密码至少 6 位");
        if (newPassword.length() > 50) throw new RuntimeException("新密码不能超过 50 位");
        User user = userRepo.findById(id).orElseThrow(() -> new RuntimeException("用户不存在"));
        if (!bcrypt.matches(oldPassword, user.getPassword())) throw new RuntimeException("原密码不正确");
        if (bcrypt.matches(newPassword, user.getPassword())) throw new RuntimeException("新密码不能与原密码相同");
        user.setPassword(bcrypt.encode(newPassword));
        user.setUpdateTime(LocalDateTime.now());
        userRepo.save(user);
        log.info("[简传] 用户 {} 修改了自己的密码", user.getUsername());
    }
}
