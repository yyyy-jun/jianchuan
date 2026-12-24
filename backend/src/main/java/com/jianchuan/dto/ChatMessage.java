package com.jianchuan.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 聊天消息 DTO（WebSocket 传输载体）
 *
 * <p>整个简传的消息协议就靠这一个类，用 {@code type} 字段区分不同场景。
 * 前端和后端通过 JSON 序列化这个对象来互发消息。
 *
 * <p>type 取值说明：
 * <ul>
 *   <li>{@code CHAT} —— 聊天消息，contentType 区分 TEXT / IMAGE / FILE（Web 端与桌面端统一落 MySQL）</li>
 *   <li>{@code CHAT_ACK} —— 服务端落库回执，携带服务端消息 ID</li>
 *   <li>{@code KICKED} —— 账号在其他端登录，当前连接被顶下线</li>
 *   <li>{@code AUTH} / {@code AUTH_OK} —— WebSocket 鉴权，AUTH 带 clientType</li>
 *   <li>{@code FILE_OFFER} / {@code FILE_ACCEPT} / {@code FILE_REJECT} —— 文件发送请求与应答</li>
 *   <li>{@code FILE_READY} / {@code FILE_PROGRESS} / {@code FILE_DONE} / {@code FILE_ERROR} / {@code FILE_CANCEL} —— 实时传输信令</li>
 *   <li>{@code MESSAGE_DELETED} / {@code GROUP_CHANGED} —— 删除与群变更通知</li>
 *   <li>{@code PING} / {@code PONG} —— 心跳保活</li>
 * </ul>
 *
 * <p>文件真实落盘名见 {@code diskName}，由 /api/upload/chunk 返回，消息入库后随历史一起返回。
 *
 * @author 简传开发
 */
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class ChatMessage {

    /** 服务端持久化消息 ID */
    private Long id;

    /** 客户端生成的消息 ID，用于发送去重和 ACK */
    private String clientMsgId;

    /** 群聊 ID；私聊为空 */
    private Long groupId;

    /** 发送者昵称，供历史记录和群聊展示 */
    private String senderName;

    /** 消息类型（如上所述） */
    private String type;

    /** 发送方设备 ID */
    private String from;

    /** 接收方设备 ID（广播时为 "ALL"） */
    private String to;

    /** 消息正文（CHAT 类型下就是聊天文本） */
    private String content;

    /** 消息时间戳（毫秒） */
    private Long timestamp;

    // ========== 以下字段用于文件传输 ==========

    /** 文件唯一 ID（UUID），贯穿整个传输流程 */
    private String fileId;

    /** 文件名（含扩展名，展示用） */
    private String fileName;

    /** 服务器 download-dir 中的真实落盘文件名（重名加序号后可能与 fileName 不同） */
    private String diskName;

    /** 文件总大小（字节） */
    private Long fileSize;

    /** 当前已传输字节数（进度消息用） */
    private Long transferred;

    /** 文件 MD5（接收方完整性校验用） */
    private String md5;

    // ========== 用户体系相关 ==========

    /** JWT Token（仅 AUTH 消息带） */
    private String token;

    /** 服务端回给前端的 userId（AUTH_OK 用） */
    private String userId;

    // ========== 扩展字段（前端自定义消息类型用） ==========

    /** 内容类型提示：例如 CHAT 消息带 contentType='IMAGE' 表示图片消息 */
    private String contentType;

    /** 发送端类型：WEB / DESKTOP，由服务端在 AUTH 时确定（用于前端标识消息来源端） */
    private String clientType;

    /** 落库标记：CHAT / CHAT_ACK 均为 true（桌面端与 Web 端消息统一写入 MySQL） */
    private Boolean persisted;
}
