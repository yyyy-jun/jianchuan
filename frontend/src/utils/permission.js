/**
 * 权限点常量（和后端 Permission.java 一一对应）
 *
 * 用法：
 *   import { PERM } from '@/utils/permission'
 *   const store = useUserStore()
 *   if (store.hasPermission(PERM.CHAT_SEND)) { ... }
 */
export const PERM = {
  CHAT_SEND: 'chat:send',
  FILE_UPLOAD: 'file:upload',
  FILE_DOWNLOAD: 'file:download',
  USER_MANAGE: 'user:manage',
  // 文件中心
  FC_UPLOAD: 'file:center:upload',
  FC_DOWNLOAD: 'file:center:download',
  FC_SHARE: 'file:center:share',
  FC_DELETE: 'file:center:delete',
  FC_MANAGE: 'file:center:manage'
}

/** 权限点中文标签（兜底用，正常都从后端 /groups/permissions 拉） */
export const PERM_LABEL = {
  [PERM.CHAT_SEND]: '聊天发消息',
  [PERM.FILE_UPLOAD]: '文件上传',
  [PERM.FILE_DOWNLOAD]: '文件下载',
  [PERM.USER_MANAGE]: '用户/分组管理',
  [PERM.FC_UPLOAD]: '文件中心-上传',
  [PERM.FC_DOWNLOAD]: '文件中心-下载',
  [PERM.FC_SHARE]: '文件中心-分享',
  [PERM.FC_DELETE]: '文件中心-删除',
  [PERM.FC_MANAGE]: '文件中心-管理所有文件'
}
