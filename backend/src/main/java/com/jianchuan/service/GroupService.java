package com.jianchuan.service;

import com.jianchuan.entity.Group;
import com.jianchuan.entity.Permission;
import com.jianchuan.entity.User;
import com.jianchuan.repository.GroupRepository;
import com.jianchuan.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

/**
 * 分组服务
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GroupService {

    private final GroupRepository groupRepo;
    private final UserRepository userRepo;

    /** 列出所有分组，并填充每个分组的成员数和分组管理员名 */
    public List<Group.GroupVO> list() {
        List<Group> all = groupRepo.findAll();
        // 批量查 adminUser
        java.util.Map<Long, String> adminNameMap = all.stream()
            .map(Group::getAdminUserId)
            .filter(java.util.Objects::nonNull)
            .distinct()
            .collect(java.util.stream.Collectors.toMap(
                id -> id,
                id -> userRepo.findById(id)
                    .map(u -> u.getNickname() != null ? u.getNickname() : u.getUsername())
                    .orElse("已注销")
            ));
        return all.stream()
            .map(g -> {
                Group.GroupVO vo = g.toVO();
                if (g.getAdminUserId() != null) {
                    vo.adminName = adminNameMap.get(g.getAdminUserId());
                }
                return vo;
            })
            .toList();
    }

    /** 创建分组 */
    public Group.GroupVO create(String name, String description, List<String> permissions) {
        if (groupRepo.existsByName(name)) {
            throw new RuntimeException("分组名已存在");
        }
        validatePermissions(permissions);
        Group g = new Group();
        g.setName(name);
        g.setDescription(description);
        g.setPermissionList(permissions);
        return groupRepo.save(g).toVO();
    }

    /** 更新分组 */
    public Group.GroupVO update(Long id, String name, String description, List<String> permissions) {
        Group g = groupRepo.findById(id).orElseThrow(() -> new RuntimeException("分组不存在"));
        if (name != null && !name.isBlank()) {
            // 重名检查（排除自己）
            if (!name.equals(g.getName()) && groupRepo.existsByName(name)) {
                throw new RuntimeException("分组名已存在");
            }
            g.setName(name);
        }
        if (description != null) g.setDescription(description);
        if (permissions != null) {
            validatePermissions(permissions);
            g.setPermissionList(permissions);
        }
        g.setUpdateTime(LocalDateTime.now());
        return groupRepo.save(g).toVO();
    }

    /** 删除分组（同时把该组下所有用户的 groupId 置空） */
    @Transactional
    public void delete(Long id) {
        Group g = groupRepo.findById(id).orElseThrow(() -> new RuntimeException("分组不存在"));
        // 把该组下所有用户的 groupId 置空
        userRepo.findAll().stream()
            .filter(u -> id.equals(u.getGroupId()))
            .forEach(u -> {
                u.setGroupId(null);
                userRepo.save(u);
            });
        groupRepo.deleteById(id);
        log.info("[简传] 分组已删除: {}", g.getName());
    }

    /** 给用户设置分组 */
    public User.UserVO assignUserGroup(Long userId, Long groupId) {
        User user = userRepo.findById(userId).orElseThrow(() -> new RuntimeException("用户不存在"));
        if (groupId != null && !groupRepo.existsById(groupId)) {
            throw new RuntimeException("分组不存在");
        }
        user.setGroupId(groupId);
        return userRepo.save(user).toVO();
    }

    /**
     * 查询用户拥有的权限集合
     * - 全局超级管理员（roleEntity.isSuperAdmin=true）：返回所有权限
     * - 普通用户：角色自带权限 ∪ 所在分组的权限（并集）
     * - 都没配：返回空集合
     */
    public List<String> getUserPermissions(Long userId) {
        return userRepo.findById(userId).map(u -> {
            if (u.isSuperAdmin()) {
                return Arrays.asList(Permission.ALL);
            }
            // 角色权限 + 分组权限的并集
            java.util.Set<String> perms = new java.util.HashSet<>();
            if (u.getRoleEntity() != null) {
                perms.addAll(u.getRoleEntity().getPermissionList());
            }
            if (u.getGroupId() != null) {
                groupRepo.findById(u.getGroupId()).ifPresent(g -> perms.addAll(g.getPermissionList()));
            }
            return new java.util.ArrayList<>(perms);
        }).orElse(List.of());
    }

    /** 校验权限点合法性 */
    private void validatePermissions(List<String> perms) {
        if (perms == null) return;
        List<String> valid = Arrays.asList(Permission.ALL);
        for (String p : perms) {
            if (!valid.contains(p)) {
                throw new RuntimeException("未知权限点: " + p);
            }
        }
    }
}
