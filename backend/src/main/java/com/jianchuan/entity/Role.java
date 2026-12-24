package com.jianchuan.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 角色表
 *
 * <p>角色 = 一组权限点的集合 + 一个"是否全局管理员"的标记。
 *
 * <p>系统内置三个角色：
 * <ul>
 *   <li>SUPER_ADMIN  — 超级管理员（拥有全部权限 + 所有管理接口）</li>
 *   <li>GROUP_ADMIN  — 分组管理员（可以配合 Group.adminUserId 使用，也可单独分配）</li>
 *   <li>USER         — 普通用户（权限由所在分组决定）</li>
 * </ul>
 *
 * <p>用户实际权限 = user.role.permissions ∪ user.group.permissions（并集）
 */
@Entity
@Table(name = "role")
@Data
@NoArgsConstructor
public class Role {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 角色代码（唯一，代码里用），如 SUPER_ADMIN */
    @Column(unique = true, nullable = false, length = 50)
    private String code;

    /** 角色名（显示用），如 "超级管理员" */
    @Column(nullable = false, length = 50)
    private String name;

    /** 描述 */
    @Column(length = 200)
    private String description;

    /**
     * 权限点集合，逗号分隔。
     * 例如："chat:send,file:upload,file:center:upload"
     * SUPER_ADMIN 角色这个字段不生效（代码里直接判 isSuperAdmin）
     */
    @Column(nullable = false, length = 500)
    private String permissions = "";

    /** 是否系统内置（内置角色不能删除） */
    @Column(nullable = false)
    private Boolean isSystem = false;

    /** 是否全局管理员（true 则拥有所有权限，不需要看 permissions 字段） */
    @Column(nullable = false)
    private Boolean isSuperAdmin = false;

    private LocalDateTime createTime = LocalDateTime.now();
    private LocalDateTime updateTime = LocalDateTime.now();

    @Transient
    public List<String> getPermissionList() {
        if (permissions == null || permissions.isBlank()) return Collections.emptyList();
        return Arrays.stream(permissions.split(","))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .collect(Collectors.toList());
    }

    public void setPermissionList(List<String> list) {
        this.permissions = (list == null || list.isEmpty()) ? "" : String.join(",", list);
        this.updateTime = LocalDateTime.now();
    }

    public RoleVO toVO() {
        RoleVO vo = new RoleVO();
        vo.id = id;
        vo.code = code;
        vo.name = name;
        vo.description = description;
        vo.permissions = getPermissionList();
        vo.isSystem = isSystem;
        vo.isSuperAdmin = isSuperAdmin;
        vo.createTime = createTime;
        vo.updateTime = updateTime;
        return vo;
    }

    @Data
    public static class RoleVO {
        public Long id;
        public String code;
        public String name;
        public String description;
        public List<String> permissions;
        public Boolean isSystem;
        public Boolean isSuperAdmin;
        public LocalDateTime createTime;
        public LocalDateTime updateTime;
    }
}
