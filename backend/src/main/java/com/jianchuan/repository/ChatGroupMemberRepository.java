package com.jianchuan.repository;

import com.jianchuan.entity.ChatGroupMember;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface ChatGroupMemberRepository extends JpaRepository<ChatGroupMember, Long> {
    List<ChatGroupMember> findByUserId(Long userId);
    List<ChatGroupMember> findByGroupId(Long groupId);
    List<ChatGroupMember> findByGroupIdIn(Collection<Long> groupIds);
    boolean existsByGroupIdAndUserId(Long groupId, Long userId);
    void deleteByGroupId(Long groupId);
    void deleteByGroupIdAndUserId(Long groupId, Long userId);
}
