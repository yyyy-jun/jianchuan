package com.jianchuan.controller;

import com.jianchuan.dto.ChatMessage;
import com.jianchuan.entity.ChatMessageEntity;
import com.jianchuan.entity.User;
import com.jianchuan.service.ChatService;
import com.jianchuan.service.MessageRouterService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 聊天群、永久历史消息和发送者删除接口 */
@RestController
@RequestMapping("/chat")
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chatService;
    private final MessageRouterService messageRouter;

    @PostMapping("/groups")
    public Map<String, Object> createGroup(@RequestBody CreateGroupDTO body, HttpServletRequest req) {
        User user = currentUser(req);
        if (user == null) return fail("未登录");
        try {
            return ok(chatService.createGroup(user.getId(), body.name, body.memberIds));
        } catch (RuntimeException e) {
            return fail(e.getMessage());
        }
    }

    @GetMapping("/groups")
    public Map<String, Object> myGroups(HttpServletRequest req) {
        User user = currentUser(req);
        if (user == null) return fail("未登录");
        return ok(chatService.listMyGroups(user.getId()));
    }

    /** 群主解散群聊 */
    @DeleteMapping("/groups/{id}")
    public Map<String, Object> dissolveGroup(@PathVariable Long id, HttpServletRequest req) {
        User user = currentUser(req);
        if (user == null) return fail("未登录");
        try {
            List<Long> memberIds = chatService.getGroupMemberIds(id);
            chatService.dissolveGroup(id, user.getId());
            messageRouter.notifyGroupChanged(memberIds, id, "DISSOLVED");
            return ok(Map.of("groupId", id));
        } catch (RuntimeException e) {
            return fail(e.getMessage());
        }
    }

    /** 普通成员退出群聊 */
    @DeleteMapping("/groups/{id}/members/me")
    public Map<String, Object> quitGroup(@PathVariable Long id, HttpServletRequest req) {
        User user = currentUser(req);
        if (user == null) return fail("未登录");
        try {
            List<Long> memberIds = chatService.getGroupMemberIds(id);
            chatService.quitGroup(id, user.getId());
            messageRouter.notifyGroupChanged(memberIds, id, "QUIT");
            return ok(Map.of("groupId", id));
        } catch (RuntimeException e) {
            return fail(e.getMessage());
        }
    }

    @GetMapping("/history")
    public Map<String, Object> history(@RequestParam(required = false) Long peerId,
                                       @RequestParam(required = false) Long groupId,
                                       @RequestParam(required = false) Long beforeId,
                                       @RequestParam(required = false) Integer limit,
                                       HttpServletRequest req) {
        User user = currentUser(req);
        if (user == null) return fail("未登录");
        try {
            return ok(chatService.history(user.getId(), peerId, groupId, beforeId, limit));
        } catch (RuntimeException e) {
            return fail(e.getMessage());
        }
    }

    @DeleteMapping("/messages/{id}")
    public Map<String, Object> deleteMessage(@PathVariable Long id, HttpServletRequest req) {
        User user = currentUser(req);
        if (user == null) return fail("未登录");
        try {
            ChatMessageEntity deleted = chatService.deleteMessage(id, user.getId());
            ChatMessage notification = chatService.toDto(deleted).toBuilder().type("MESSAGE_DELETED").build();
            messageRouter.notifyDeleted(notification);
            return ok(Map.of("deleted", id));
        } catch (RuntimeException e) {
            return fail(e.getMessage());
        }
    }

    private User currentUser(HttpServletRequest req) {
        Object value = req.getAttribute("currentUser");
        return value instanceof User ? (User) value : null;
    }

    private Map<String, Object> ok(Object data) {
        Map<String, Object> result = new HashMap<>();
        result.put("code", 0);
        result.put("data", data);
        return result;
    }

    private Map<String, Object> fail(String message) {
        Map<String, Object> result = new HashMap<>();
        result.put("code", -1);
        result.put("msg", message);
        return result;
    }

    @Data
    public static class CreateGroupDTO {
        private String name;
        private List<Long> memberIds;
    }
}
