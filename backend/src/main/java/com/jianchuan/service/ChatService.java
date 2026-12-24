package com.jianchuan.service;

import com.jianchuan.dto.ChatMessage;
import com.jianchuan.entity.ChatGroup;
import com.jianchuan.entity.ChatGroupMember;
import com.jianchuan.entity.ChatMessageEntity;
import com.jianchuan.entity.User;
import com.jianchuan.repository.ChatGroupMemberRepository;
import com.jianchuan.repository.ChatGroupRepository;
import com.jianchuan.repository.ChatMessageRepository;
import com.jianchuan.repository.UserRepository;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 聊天群与永久消息服务 */
@Service
@RequiredArgsConstructor
public class ChatService {

    private final ChatGroupRepository groupRepo;
    private final ChatGroupMemberRepository memberRepo;
    private final ChatMessageRepository messageRepo;
    private final UserRepository userRepo;

    /** 任何登录用户均可建群，创建者自动成为群主和成员 */
    @Transactional
    public GroupVO createGroup(Long ownerId, String name, List<Long> memberIds) {
        String groupName = name == null ? "" : name.trim();
        if (groupName.isEmpty()) throw new RuntimeException("群名称不能为空");
        if (groupName.length() > 50) throw new RuntimeException("群名称不能超过 50 个字符");
        userRepo.findById(ownerId).orElseThrow(() -> new RuntimeException("创建者不存在"));

        LinkedHashSet<Long> selected = memberIds == null ? new LinkedHashSet<>() : memberIds.stream()
            .filter(Objects::nonNull).collect(Collectors.toCollection(LinkedHashSet::new));
        selected.remove(ownerId);
        if (selected.isEmpty()) throw new RuntimeException("请至少选择一名其他成员");
        List<User> selectedUsers = userRepo.findAllById(selected);
        if (selectedUsers.size() != selected.size()) throw new RuntimeException("成员中包含不存在的用户");
        if (selectedUsers.stream().anyMatch(u -> u.getStatus() != null && u.getStatus() == 0)) {
            throw new RuntimeException("不能邀请已禁用用户");
        }

        ChatGroup group = new ChatGroup();
        group.setName(groupName);
        group.setOwnerId(ownerId);
        group = groupRepo.save(group);

        LinkedHashSet<Long> allIds = new LinkedHashSet<>();
        allIds.add(ownerId);
        allIds.addAll(selected);
        final Long groupId = group.getId();
        List<ChatGroupMember> members = memberRepo.saveAll(allIds.stream()
            .map(userId -> new ChatGroupMember(groupId, userId)).toList());
        Map<Long, User> users = userRepo.findAllById(allIds).stream()
            .collect(Collectors.toMap(User::getId, Function.identity()));
        return toGroupVO(group, members, users);
    }

    @Transactional(readOnly = true)
    public List<GroupVO> listMyGroups(Long userId) {
        List<ChatGroupMember> mine = memberRepo.findByUserId(userId);
        if (mine.isEmpty()) return List.of();
        List<Long> groupIds = mine.stream().map(ChatGroupMember::getGroupId).distinct().toList();
        List<ChatGroup> groups = new ArrayList<>(groupRepo.findAllById(groupIds));
        groups.sort(Comparator.comparing(ChatGroup::getCreateTime).reversed());

        Map<Long, List<ChatGroupMember>> membersByGroup = memberRepo.findByGroupIdIn(groupIds).stream()
            .collect(Collectors.groupingBy(ChatGroupMember::getGroupId));
        Set<Long> userIds = membersByGroup.values().stream().flatMap(Collection::stream)
            .map(ChatGroupMember::getUserId).collect(Collectors.toSet());
        groups.forEach(g -> userIds.add(g.getOwnerId()));
        Map<Long, User> users = userRepo.findAllById(userIds).stream()
            .collect(Collectors.toMap(User::getId, Function.identity()));

        return groups.stream()
            .map(g -> toGroupVO(g, membersByGroup.getOrDefault(g.getId(), List.of()), users))
            .toList();
    }

    /** 校验聊天消息内容与接收目标，MySQL 落库与桌面端仅转发两条路径共用 */
    @Transactional(readOnly = true)
    public String validateChatMessage(ChatMessage source, Long senderId) {
        if (source.getTo() == null || source.getTo().isBlank()) throw new RuntimeException("消息接收方不能为空");
        String contentType = source.getContentType() == null ? "TEXT" : source.getContentType().trim().toUpperCase();
        if (!contentType.equals("TEXT") && !contentType.equals("IMAGE") && !contentType.equals("FILE")) {
            throw new RuntimeException("不支持的聊天内容类型");
        }
        if (contentType.equals("TEXT") && (source.getContent() == null || source.getContent().isBlank())) {
            throw new RuntimeException("聊天内容不能为空");
        }
        if (source.getContent() != null && source.getContent().length() > 10000) {
            throw new RuntimeException("单条消息不能超过 10000 个字符");
        }
        if ((contentType.equals("IMAGE") || contentType.equals("FILE"))
                && (source.getFileName() == null || source.getFileName().isBlank())) {
            throw new RuntimeException("文件消息缺少文件信息");
        }

        String target = source.getTo().trim();
        if (target.startsWith("G:")) {
            Long groupId = parseId(target.substring(2), "群 ID 不正确");
            if (!groupRepo.existsById(groupId)) throw new RuntimeException("聊天群不存在");
            if (!memberRepo.existsByGroupIdAndUserId(groupId, senderId)) {
                throw new RuntimeException("你不是该群成员，不能发送消息");
            }
        } else {
            Long receiverId = parseId(target, "接收者 ID 不正确");
            if (Objects.equals(senderId, receiverId)) throw new RuntimeException("不能给自己发送私聊消息");
            User receiver = userRepo.findById(receiverId).orElseThrow(() -> new RuntimeException("接收用户不存在"));
            if (receiver.getStatus() != null && receiver.getStatus() == 0) throw new RuntimeException("接收用户已被禁用");
        }
        return target;
    }

    /** 持久化一条私聊或群聊消息，并返回带服务端 ID 的传输对象 */
    @Transactional
    public ChatMessage persistMessage(ChatMessage source, Long senderId) {
        String target = validateChatMessage(source, senderId);
        String contentType = source.getContentType() == null ? "TEXT" : source.getContentType().trim().toUpperCase();

        ChatMessageEntity entity = new ChatMessageEntity();
        entity.setSenderId(senderId);
        entity.setClientMsgId(normalizeClientMsgId(source.getClientMsgId()));
        entity.setContentType(contentType);
        entity.setContent(source.getContent());
        entity.setFileId(source.getFileId());
        entity.setFileName(source.getFileName());
        entity.setDiskName(source.getDiskName());
        entity.setFileSize(source.getFileSize());

        if (target.startsWith("G:")) {
            Long groupId = parseId(target.substring(2), "群 ID 不正确");
            entity.setGroupId(groupId);
            entity.setConversationKey(groupKey(groupId));
        } else {
            Long receiverId = parseId(target, "接收者 ID 不正确");
            entity.setReceiverId(receiverId);
            entity.setConversationKey(privateKey(senderId, receiverId));
        }

        if (entity.getClientMsgId() != null) {
            Optional<ChatMessageEntity> existing = messageRepo.findBySenderIdAndClientMsgId(senderId, entity.getClientMsgId());
            if (existing.isPresent()) {
                if (!existing.get().getConversationKey().equals(entity.getConversationKey())) {
                    throw new RuntimeException("客户端消息 ID 已用于其他会话");
                }
                return toDto(existing.get());
            }
        }
        return toDto(messageRepo.save(entity));
    }

    /** 游标分页查询私聊或群聊历史，返回结果按时间升序 */
    @Transactional(readOnly = true)
    public HistoryResult history(Long userId, Long peerId, Long groupId, Long beforeId, Integer limit) {
        if ((peerId == null) == (groupId == null)) throw new RuntimeException("私聊和群聊参数必须且只能传一个");
        String conversationKey;
        if (groupId != null) {
            if (!memberRepo.existsByGroupIdAndUserId(groupId, userId)) {
                throw new RuntimeException("你不是该群成员，不能查看历史消息");
            }
            conversationKey = groupKey(groupId);
        } else {
            if (!userRepo.existsById(peerId)) throw new RuntimeException("聊天用户不存在");
            conversationKey = privateKey(userId, peerId);
        }

        int pageSize = Math.min(Math.max(limit == null ? 30 : limit, 1), 100);
        Long cursor = beforeId != null && beforeId > 0 ? beforeId : null;
        List<ChatMessageEntity> rows = new ArrayList<>(messageRepo.findHistory(
            conversationKey, cursor, PageRequest.of(0, pageSize + 1)));
        boolean hasMore = rows.size() > pageSize;
        if (hasMore) rows = new ArrayList<>(rows.subList(0, pageSize));
        Collections.reverse(rows);

        Map<Long, String> senderNames = userRepo.findAllById(rows.stream()
                .map(ChatMessageEntity::getSenderId).distinct().toList()).stream()
            .collect(Collectors.toMap(User::getId, this::displayName));
        List<ChatMessage> items = rows.stream().map(m -> toDto(m, senderNames.get(m.getSenderId()))).toList();
        return new HistoryResult(items, hasMore);
    }

    /** 只有原发送者可以删除；采用逻辑删除，正常消息永不过期 */
    @Transactional
    public ChatMessageEntity deleteMessage(Long messageId, Long operatorId) {
        ChatMessageEntity message = messageRepo.findById(messageId)
            .orElseThrow(() -> new RuntimeException("消息不存在"));
        if (!Objects.equals(message.getSenderId(), operatorId)) {
            throw new RuntimeException("只能删除自己发送的消息");
        }
        if (message.getDeletedAt() == null) {
            message.setDeletedAt(LocalDateTime.now());
            messageRepo.save(message);
        }
        return message;
    }

    public List<Long> getGroupMemberIds(Long groupId) {
        return memberRepo.findByGroupId(groupId).stream().map(ChatGroupMember::getUserId).toList();
    }

    /** 群主解散群聊：删除群、全部成员关系和该群历史消息 */
    @Transactional
    public void dissolveGroup(Long groupId, Long operatorId) {
        ChatGroup group = groupRepo.findById(groupId)
            .orElseThrow(() -> new RuntimeException("聊天群不存在"));
        if (!Objects.equals(group.getOwnerId(), operatorId)) {
            throw new RuntimeException("只有群主可以解散该群聊");
        }
        messageRepo.deleteByConversationKey(groupKey(groupId));
        memberRepo.deleteByGroupId(groupId);
        groupRepo.delete(group);
    }

    /** 普通成员退出群聊；群主只能解散，不能退出 */
    @Transactional
    public void quitGroup(Long groupId, Long operatorId) {
        ChatGroup group = groupRepo.findById(groupId)
            .orElseThrow(() -> new RuntimeException("聊天群不存在"));
        if (Objects.equals(group.getOwnerId(), operatorId)) {
            throw new RuntimeException("群主不能退出群聊，请直接解散");
        }
        if (!memberRepo.existsByGroupIdAndUserId(groupId, operatorId)) {
            throw new RuntimeException("你不在该群聊中");
        }
        memberRepo.deleteByGroupIdAndUserId(groupId, operatorId);
    }

    public ChatMessage toDto(ChatMessageEntity entity) {
        String senderName = userRepo.findById(entity.getSenderId()).map(this::displayName).orElse("用户#" + entity.getSenderId());
        return toDto(entity, senderName);
    }

    private ChatMessage toDto(ChatMessageEntity entity, String senderName) {
        return ChatMessage.builder()
            .id(entity.getId())
            .type("CHAT")
            .persisted(true)
            .from(String.valueOf(entity.getSenderId()))
            .to(entity.getGroupId() != null ? groupTarget(entity.getGroupId()) : String.valueOf(entity.getReceiverId()))
            .groupId(entity.getGroupId())
            .senderName(senderName)
            .clientMsgId(entity.getClientMsgId())
            .contentType(entity.getContentType())
            .content(entity.getContent())
            .fileId(entity.getFileId())
            .fileName(entity.getFileName())
            .diskName(entity.getDiskName())
            .fileSize(entity.getFileSize())
            .timestamp(entity.getCreatedAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
            .build();
    }

    private GroupVO toGroupVO(ChatGroup group, List<ChatGroupMember> members, Map<Long, User> users) {
        List<MemberVO> memberVOs = members.stream().map(member -> {
            User user = users.get(member.getUserId());
            return MemberVO.builder()
                .userId(member.getUserId())
                .username(user == null ? null : user.getUsername())
                .nickname(user == null ? "用户#" + member.getUserId() : displayName(user))
                .build();
        }).toList();
        return GroupVO.builder()
            .id(group.getId()).name(group.getName()).ownerId(group.getOwnerId())
            .createTime(group.getCreateTime()).members(memberVOs).build();
    }

    private String displayName(User user) {
        return user.getNickname() == null || user.getNickname().isBlank() ? user.getUsername() : user.getNickname();
    }

    /** 发送者显示名（供桌面端未落库消息转发时补齐 senderName，群聊展示用） */
    public String getDisplayName(Long userId) {
        return userRepo.findById(userId).map(this::displayName).orElse("用户#" + userId);
    }

    private String normalizeClientMsgId(String clientMsgId) {
        if (clientMsgId == null || clientMsgId.isBlank()) return null;
        String value = clientMsgId.trim();
        if (value.length() > 64) throw new RuntimeException("客户端消息 ID 过长");
        return value;
    }

    private Long parseId(String value, String error) {
        try {
            long id = Long.parseLong(value);
            if (id <= 0) throw new NumberFormatException();
            return id;
        } catch (NumberFormatException e) {
            throw new RuntimeException(error);
        }
    }

    private String privateKey(Long first, Long second) {
        return "P:" + Math.min(first, second) + ":" + Math.max(first, second);
    }

    private String groupKey(Long groupId) { return groupTarget(groupId); }
    private String groupTarget(Long groupId) { return "G:" + groupId; }

    @Data
    @Builder
    public static class GroupVO {
        private Long id;
        private String name;
        private Long ownerId;
        private LocalDateTime createTime;
        private List<MemberVO> members;
    }

    @Data
    @Builder
    public static class MemberVO {
        private Long userId;
        private String username;
        private String nickname;
    }

    @Data
    @AllArgsConstructor
    public static class HistoryResult {
        private List<ChatMessage> items;
        private boolean hasMore;
    }
}
