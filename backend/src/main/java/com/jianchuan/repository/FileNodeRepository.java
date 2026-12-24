package com.jianchuan.repository;

import com.jianchuan.entity.FileNode;
import com.jianchuan.entity.FileNode.Scope;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface FileNodeRepository extends JpaRepository<FileNode, Long> {

    /** 列出某个目录下、某个用户的所有直接子节点 */
    List<FileNode> findByOwnerIdAndParentIdOrderByTypeDescNameAsc(Long ownerId, Long parentId);

    /** 列出某用户根目录下的所有节点（parentId IS NULL） */
    List<FileNode> findByOwnerIdAndParentIdIsNullOrderByTypeDescNameAsc(Long ownerId);

    /** 某用户的所有文件（用于统计容量等） */
    List<FileNode> findByOwnerId(Long ownerId);

    /** 同目录下是否已存在同名（避免冲突） */
    boolean existsByOwnerIdAndParentIdAndName(Long ownerId, Long parentId, String name);

    // ========== 私有空间（只关心 scope=PRIVATE） ==========

    List<FileNode> findByOwnerIdAndScopeAndParentIdIsNullOrderByTypeDescNameAsc(Long ownerId, Scope scope);

    List<FileNode> findByOwnerIdAndScopeAndParentIdOrderByTypeDescNameAsc(Long ownerId, Scope scope, Long parentId);

    // ========== 公开 / 部门空间 ==========

    /** 公开空间某目录下的子节点（deptId 为空） */
    @Query("select n from FileNode n where n.scope = :scope and n.deptId is null " +
           "and ((:parentId is null and n.parentId is null) or n.parentId = :parentId) " +
           "order by n.type desc, n.name asc")
    List<FileNode> findPublicChildren(@Param("scope") Scope scope, @Param("parentId") Long parentId);

    /** 部门空间某目录下的子节点 */
    @Query("select n from FileNode n where n.scope = :scope and n.deptId = :deptId " +
           "and ((:parentId is null and n.parentId is null) or n.parentId = :parentId) " +
           "order by n.type desc, n.name asc")
    List<FileNode> findDeptChildren(@Param("scope") Scope scope, @Param("deptId") Long deptId, @Param("parentId") Long parentId);

    /** 公开空间同目录重名数量 */
    @Query("select count(n) from FileNode n where n.scope = :scope and n.deptId is null " +
           "and ((:parentId is null and n.parentId is null) or n.parentId = :parentId) and n.name = :name")
    long countPublicSameName(@Param("scope") Scope scope, @Param("parentId") Long parentId, @Param("name") String name);

    /** 部门空间同目录重名数量 */
    @Query("select count(n) from FileNode n where n.scope = :scope and n.deptId = :deptId " +
           "and ((:parentId is null and n.parentId is null) or n.parentId = :parentId) and n.name = :name")
    long countDeptSameName(@Param("scope") Scope scope, @Param("deptId") Long deptId,
                           @Param("parentId") Long parentId, @Param("name") String name);

    /** 递归删除时按父节点取子节点（不区分 owner，用于共享空间） */
    List<FileNode> findByParentIdOrderByTypeDescNameAsc(Long parentId);
}
