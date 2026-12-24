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
 * 用户分组
 *
 * <p>一个分组 = 一组权限点的集合
 * <pre>
 * 用户 (User) ──group_id──&gt; 分组 (Group) ──permissions──&gt; "chat:send,file:upload"
 *
 * 用户登录后拥有其所在分组绑定的所有权限。
 * 管理员（role=ADMIN）默认拥有全部权限，不受分组限制。
 * </pre>
 */
@Entity
@Table(name = "`group`")
@Data
@NoArgsConstructor
public class Group {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 分组名，如 "技术组"、"文件传输组" */
    @Column(nullable = false, length = 50)
    private String name;

    /** 分组描述 */
    @Column(length = 200)
    private String description;

    /**
     * 权限点集合，逗号分隔。
     * 例如： "chat:send,file:upload,file:download"
     * 可用值见 {@link Permission}
     */
    @Column(nullable = false, length = 500)
    private String permissions = "";

    /** 分组管理员用户 ID（可空）。该用户能管理本组成员、重置本组成员密码 */
    @Column(name = "admin_user_id")
    private Long adminUserId;

    private LocalDateTime createTime = LocalDateTime.now();
    private LocalDateTime updateTime = LocalDateTime.now();

    /** 把 permissions 字符串拆成 List */
    @Transient
    public List<String> getPermissionList() {
        if (permissions == null || permissions.isBlank()) return Collections.emptyList();
        return Arrays.stream(permissions.split(","))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .collect(Collectors.toList());
    }

    /** 从 List 写回 permissions 字符串 */
    public void setPermissionList(List<String> list) {
        this.permissions = (list == null || list.isEmpty()) ? "" : String.join(",", list);
        this.updateTime = LocalDateTime.now();
    }

    /** 是否拥有某权限 */
    @Transient
    public boolean hasPermission(String perm) {
        return getPermissionList().contains(perm);
    }

    /** 对外 VO（不含 jpa 内部字段） */
    public GroupVO toVO() {
        GroupVO vo = new GroupVO();
        vo.id = this.id;
        vo.name = this.name;
        vo.description = this.description;
        vo.permissions = this.getPermissionList();
        vo.adminUserId = this.adminUserId;
        vo.createTime = this.createTime;
        vo.updateTime = this.updateTime;
        return vo;
    }

    @Data
    public static class GroupVO {
        public Long id;
        public String name;
        public String description;
        public List<String> permissions;
        public Long adminUserId;
        public String adminName;  // 由 service 层填充
        public LocalDateTime createTime;
        public LocalDateTime updateTime;
    }
}
