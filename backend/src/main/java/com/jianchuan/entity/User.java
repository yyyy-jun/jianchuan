package com.jianchuan.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 用户表（对应 MySQL 的 user 表）
 *
 * <p>为什么简传需要用户体系？
 * <pre>
 * 没有用户体系之前，"设备身份" 靠：
 *   - HTTP 请求 → getRemoteAddr() 拿 IP
 *   - WebSocket → 握手时传 deviceId
 * 问题：IP 会变，deviceId 清浏览器缓存就丢了，机器重装就重置。
 *
 * 有了用户体系之后：
 *   - 登录后拿到 JWT → 前端存 localStorage
 *   - 每次请求自动带 Authorization 头
 *   - 后端从 JWT 里解析 userId → 100% 确定"谁在访问"
 *   - 注册时还能存 nickname（机器名）、role（管理员能管理用户）
 * </pre>
 */
@Entity
@Table(name = "user")
@Data
@NoArgsConstructor
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true, nullable = false, length = 50)
    private String username;      // 登录账号

    @Column(nullable = false, length = 100)
    private String password;      // BCrypt 加密后的密码

    @Column(length = 50)
    private String nickname;     // 显示昵称（默认同 username）

    @Column(length = 255)
    private String avatarUrl;    // 头像 URL（暂时不用）

    /**
     * 旧角色枚举字段（USER/ADMIN），保留用于启动时迁移到新 roleId。
     * 新代码请一律用 {@link #roleId} + {@link #roleEntity} 判断。
     */
    @Deprecated
    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private Role role = Role.USER;

    /** 新角色外键（关联 role 表） */
    @Column(name = "role_id")
    private Long roleId;

    /** 角色实体（EAGER 加载，登录后马上要判断权限） */
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "role_id", insertable = false, updatable = false)
    private com.jianchuan.entity.Role roleEntity;

    /** 1 = 启用，0 = 禁用（管理员可以禁用某个账号） */
    private Integer status = 1;

    /** 所属分组 ID，null 表示未分组（用默认权限） */
    @Column(name = "group_id")
    private Long groupId;

    /** 最后一次登录的客户端 IP */
    @Column(length = 50)
    private String lastLoginIp;

    /** 最后一次登录时间 */
    private LocalDateTime lastLoginTime;

    private LocalDateTime createTime = LocalDateTime.now();

    private LocalDateTime updateTime = LocalDateTime.now();

    public enum Role { USER, ADMIN }

    /** 是否全局超级管理员（基于 roleEntity.isSuperAdmin） */
    @Transient
    public boolean isSuperAdmin() {
        return roleEntity != null && Boolean.TRUE.equals(roleEntity.getIsSuperAdmin());
    }

    /** 对外暴露的"安全"拷贝（不含 password），前端返回用 */
    public UserVO toVO() {
        UserVO vo = new UserVO();
        vo.id = this.id;
        vo.username = this.username;
        vo.nickname = this.nickname;
        vo.roleId = this.roleId;
        vo.roleCode = this.roleEntity != null ? this.roleEntity.getCode() : null;
        vo.roleName = this.roleEntity != null ? this.roleEntity.getName() : null;
        vo.isSuperAdmin = this.isSuperAdmin();
        vo.status = this.status;
        vo.groupId = this.groupId;
        vo.lastLoginIp = this.lastLoginIp;
        vo.lastLoginTime = this.lastLoginTime;
        vo.createTime = this.createTime;
        return vo;
    }

    /** VO：返回给前端的用户信息，不含密码 */
    @Data
    public static class UserVO {
        public Long id;
        public String username;
        public String nickname;
        public Long roleId;
        public String roleCode;
        public String roleName;
        public Boolean isSuperAdmin;
        public Integer status;
        public Long groupId;
        public String lastLoginIp;
        public LocalDateTime lastLoginTime;
        public LocalDateTime createTime;
    }
}
