package com.jianchuan.entity;

/**
 * 权限点常量
 *
 * <p>新增权限点时同步：
 * <ol>
 *   <li>在这里加常量</li>
 *   <li>前端 src/utils/permission.js 加同名常量</li>
 *   <li>UserManage.vue 的分组编辑对话框加 checkbox</li>
 *   <li>相关 Controller / WebSocket handler 用 @RequirePermission 标记</li>
 * </ol>
 */
public final class Permission {
    private Permission() {}

    /** 聊天发消息（文字/图片） */
    public static final String CHAT_SEND = "chat:send";

    /** 文件上传（FILE_OFFER → FILE_ACCEPT 流程的发起方） */
    public static final String FILE_UPLOAD = "file:upload";

    /** 文件下载（含图片预览下载） */
    public static final String FILE_DOWNLOAD = "file:download";

    /** 用户管理 + 分组管理（仅管理员可分配） */
    public static final String USER_MANAGE = "user:manage";

    // ========== 文件中心 ==========

    /** 文件中心 - 上传 */
    public static final String FC_UPLOAD = "file:center:upload";

    /** 文件中心 - 下载 */
    public static final String FC_DOWNLOAD = "file:center:download";

    /** 文件中心 - 分享给其他用户 */
    public static final String FC_SHARE = "file:center:share";

    /** 文件中心 - 删除自己的文件 */
    public static final String FC_DELETE = "file:center:delete";

    /** 文件中心 - 管理所有用户的文件（含删除别人的） */
    public static final String FC_MANAGE = "file:center:manage";

    /** 所有可用权限点 */
    public static final String[] ALL = {
        CHAT_SEND, FILE_UPLOAD, FILE_DOWNLOAD, USER_MANAGE,
        FC_UPLOAD, FC_DOWNLOAD, FC_SHARE, FC_DELETE, FC_MANAGE
    };

    /** 权限点中文标签（前端展示用） */
    public static String label(String perm) {
        return switch (perm) {
            case CHAT_SEND -> "聊天发消息";
            case FILE_UPLOAD -> "文件上传";
            case FILE_DOWNLOAD -> "文件下载";
            case USER_MANAGE -> "用户/分组管理";
            case FC_UPLOAD -> "文件中心-上传";
            case FC_DOWNLOAD -> "文件中心-下载";
            case FC_SHARE -> "文件中心-分享";
            case FC_DELETE -> "文件中心-删除";
            case FC_MANAGE -> "文件中心-管理所有文件";
            default -> perm;
        };
    }
}
