package com.jianchuan.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 文件中心节点（文件 / 目录共用一张表）
 *
 * <p>用 type 字段区分：
 * <ul>
 *   <li>DIR  — 目录（用户自己创建用来分类）</li>
 *   <li>FILE — 文件（用户上传的实体）</li>
 * </ul>
 *
 * <p>通过 parentId 组成树形结构，parentId=null 表示根目录。
 *
 * <p>可见性：文件默认只对 owner 可见，通过 FileShare 表分享给指定用户后，被分享者也能看到。
 */
@Entity
@Table(name = "file_node", indexes = {
    @Index(name = "idx_owner", columnList = "owner_id"),
    @Index(name = "idx_parent", columnList = "parent_id")
})
@Data
@NoArgsConstructor
public class FileNode {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 父目录 ID，null 表示根目录 */
    @Column(name = "parent_id")
    private Long parentId;

    /** 文件名 / 目录名 */
    @Column(nullable = false, length = 255)
    private String name;

    /** DIR / FILE */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private NodeType type;

    /** 文件大小（字节）。目录为 0 */
    private Long size = 0L;

    /** MIME 类型，仅 FILE 有值 */
    @Column(length = 100)
    private String mimeType;

    /** 磁盘存储相对路径（仅 FILE），基于 jianchuan.file-center-dir 配置项 */
    @Column(length = 500)
    private String storagePath;

    /** 拥有者（上传者 / 创建者） */
    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    /** 拥有者用户名（冗余，避免每次都 join） */
    @Column(length = 50)
    private String ownerName;

    private LocalDateTime createTime = LocalDateTime.now();
    private LocalDateTime updateTime = LocalDateTime.now();

    /** 可见范围：PRIVATE 仅自己 / PUBLIC 公开文件夹 / DEPT 部门文件夹 */
    @Enumerated(EnumType.STRING)
    @Column(length = 10, columnDefinition = "varchar(10) default 'PRIVATE'")
    private Scope scope = Scope.PRIVATE;

    /** 部门 ID（scope=DEPT 时有效，取上传者所属分组） */
    @Column(name = "dept_id")
    private Long deptId;

    public enum NodeType { DIR, FILE }
    public enum Scope { PRIVATE, PUBLIC, DEPT }

    public FileNodeVO toVO() {
        FileNodeVO vo = new FileNodeVO();
        vo.id = id;
        vo.parentId = parentId;
        vo.name = name;
        vo.type = type.name();
        vo.size = size;
        vo.mimeType = mimeType;
        vo.ownerId = ownerId;
        vo.ownerName = ownerName;
        vo.scope = scope != null ? scope.name() : Scope.PRIVATE.name();
        vo.deptId = deptId;
        vo.createTime = createTime;
        vo.updateTime = updateTime;
        return vo;
    }

    @Data
    public static class FileNodeVO {
        public Long id;
        public Long parentId;
        public String name;
        public String type;     // DIR / FILE
        public Long size;
        public String mimeType;
        public Long ownerId;
        public String ownerName;
        public String scope;    // PRIVATE / PUBLIC / DEPT
        public Long deptId;
        public LocalDateTime createTime;
        public LocalDateTime updateTime;
        /** 仅"我收到的分享"里有：分享者信息 */
        public String sharedByName;
    }
}
