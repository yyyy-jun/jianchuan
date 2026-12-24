package com.jianchuan.controller;

import com.jianchuan.config.JianChuanProperties;
import com.jianchuan.entity.FileNode;
import com.jianchuan.entity.User;
import com.jianchuan.service.FileCenterService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 文件中心接口
 *
 * <p>路径前缀 /api/files
 *
 * <p>权限校验在 PermissionInterceptor 做：
 * <ul>
 *   <li>POST /api/files/upload        → file:center:upload</li>
 *   <li>GET  /api/files/download/**   → file:center:download</li>
 *   <li>POST /api/files/{id}/share    → file:center:share</li>
 *   <li>DELETE /api/files/{id}        → file:center:delete</li>
 *   <li>其他 GET 仅需登录</li>
 * </ul>
 */
@Slf4j
@RestController
@RequestMapping("/files")
@RequiredArgsConstructor
public class FileCenterController {

    private final FileCenterService service;
    private final JianChuanProperties props;

    // ========== 上传 ==========

    /** POST /api/files/upload?parentId=xx&scope=PRIVATE|PUBLIC|DEPT  multipart 上传 */
    @PostMapping("/upload")
    public Map<String, Object> upload(@RequestParam(value = "parentId", required = false) Long parentId,
                                      @RequestParam(value = "scope", required = false, defaultValue = "PRIVATE") String scope,
                                      @RequestParam("file") MultipartFile file,
                                      HttpServletRequest req) {
        User user = currentUser(req);
        try {
            return ok(service.upload(user, parentId, file, parseScope(scope)));
        } catch (IOException | RuntimeException e) {
            log.warn("[简传] 文件中心上传失败: {}", e.getMessage());
            return fail(-1, e.getMessage());
        }
    }

    /** 把前端传来的 scope 字符串转成枚举，非法值按私有处理 */
    private FileNode.Scope parseScope(String scope) {
        try {
            return FileNode.Scope.valueOf(scope.trim().toUpperCase());
        } catch (Exception e) {
            return FileNode.Scope.PRIVATE;
        }
    }

    // ========== 列表 ==========

    /** GET /api/files/list?parentId=xx&name=&ownerName=&startDate=&endDate=  我的文件 */
    @GetMapping("/list")
    public Map<String, Object> list(@RequestParam(value = "parentId", required = false) Long parentId,
                                    @RequestParam(value = "name", required = false) String name,
                                    @RequestParam(value = "ownerName", required = false) String ownerName,
                                    @RequestParam(value = "startDate", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                                    @RequestParam(value = "endDate", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
                                    HttpServletRequest req) {
        User user = currentUser(req);
        try {
            return ok(service.listMine(user, parentId, name, ownerName, startDate, endDate));
        } catch (RuntimeException e) {
            return fail(-1, e.getMessage());
        }
    }

    /** GET /api/files/public/list?parentId=xx&name=&ownerName=&startDate=&endDate=  公开文件夹 */
    @GetMapping("/public/list")
    public Map<String, Object> listPublic(@RequestParam(value = "parentId", required = false) Long parentId,
                                          @RequestParam(value = "name", required = false) String name,
                                          @RequestParam(value = "ownerName", required = false) String ownerName,
                                          @RequestParam(value = "startDate", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                                          @RequestParam(value = "endDate", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        try {
            return ok(service.listPublic(parentId, name, ownerName, startDate, endDate));
        } catch (RuntimeException e) {
            return fail(-1, e.getMessage());
        }
    }

    /** GET /api/files/dept/list?parentId=xx&name=&ownerName=&startDate=&endDate=  本部门文件夹 */
    @GetMapping("/dept/list")
    public Map<String, Object> listDept(@RequestParam(value = "parentId", required = false) Long parentId,
                                        @RequestParam(value = "name", required = false) String name,
                                        @RequestParam(value = "ownerName", required = false) String ownerName,
                                        @RequestParam(value = "startDate", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                                        @RequestParam(value = "endDate", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
                                        HttpServletRequest req) {
        User user = currentUser(req);
        try {
            return ok(service.listDept(user, parentId, name, ownerName, startDate, endDate));
        } catch (RuntimeException e) {
            return fail(-1, e.getMessage());
        }
    }

    /** GET /api/files/shared-to-me  我收到的分享 */
    @GetMapping("/shared-to-me")
    public Map<String, Object> sharedToMe(HttpServletRequest req) {
        User user = currentUser(req);
        return ok(service.listSharedToMe(user));
    }

    /** GET /api/files/breadcrumb?nodeId=xx  面包屑路径 */
    @GetMapping("/breadcrumb")
    public Map<String, Object> breadcrumb(@RequestParam(value = "nodeId", required = false) Long nodeId,
                                          HttpServletRequest req) {
        User user = currentUser(req);
        return ok(service.breadcrumb(user, nodeId));
    }

    // ========== 目录操作 ==========

    /** POST /api/files/mkdir  新建目录（scope 决定私有 / 公开 / 部门） */
    @PostMapping("/mkdir")
    public Map<String, Object> mkdir(@RequestBody MkdirDTO body, HttpServletRequest req) {
        User user = currentUser(req);
        try {
            return ok(service.mkdir(user, body.parentId, body.name, parseScope(body.scope)));
        } catch (RuntimeException e) {
            return fail(-1, e.getMessage());
        }
    }

    /** PUT /api/files/{id}/rename  重命名 */
    @PutMapping("/{id}/rename")
    public Map<String, Object> rename(@PathVariable Long id, @RequestBody RenameDTO body, HttpServletRequest req) {
        User user = currentUser(req);
        try {
            return ok(service.rename(user, id, body.name));
        } catch (RuntimeException e) {
            return fail(-1, e.getMessage());
        }
    }

    /** DELETE /api/files/{id}  删除（自己的 or 管理员） */
    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable Long id, HttpServletRequest req) {
        User user = currentUser(req);
        try {
            service.delete(user, id);
            return ok(Map.of("deleted", id));
        } catch (RuntimeException e) {
            return fail(-1, e.getMessage());
        }
    }

    // ========== 分享 ==========

    /** POST /api/files/{id}/share  分享给指定用户 */
    @PostMapping("/{id}/share")
    public Map<String, Object> share(@PathVariable Long id, @RequestBody ShareDTO body, HttpServletRequest req) {
        User user = currentUser(req);
        try {
            service.share(user, id, body.toUserIds);
            return ok(Map.of("shared", id));
        } catch (RuntimeException e) {
            return fail(-1, e.getMessage());
        }
    }

    /** GET /api/files/{id}/shares  查看某文件我分享给了谁 */
    @GetMapping("/{id}/shares")
    public Map<String, Object> listShares(@PathVariable Long id, HttpServletRequest req) {
        User user = currentUser(req);
        try {
            return ok(service.listSharesOf(user, id));
        } catch (RuntimeException e) {
            return fail(-1, e.getMessage());
        }
    }

    /** DELETE /api/files/{id}/shares/{toUserId}  取消分享 */
    @DeleteMapping("/{id}/shares/{toUserId}")
    public Map<String, Object> unshare(@PathVariable Long id, @PathVariable Long toUserId, HttpServletRequest req) {
        User user = currentUser(req);
        try {
            service.unshare(user, id, toUserId);
            return ok(Map.of("unshared", id, "toUserId", toUserId));
        } catch (RuntimeException e) {
            return fail(-1, e.getMessage());
        }
    }

    // ========== 下载 ==========

    /**
     * GET /api/files/download/{id}
     *
     * <p>性能优化点：
     * <ul>
     *   <li>支持 HTTP Range（断点续传 / IDM 多线程下载）</li>
     *   <li>FileChannel + 大 buffer（1MB 可配置）</li>
     *   <li>Cache-Control 私有缓存，浏览器二次打开不重新下载</li>
     * </ul>
     *
     * <p>本人 / 被分享者 / 管理员可下。支持 ?token=xxx 让 &lt;a&gt; / window.open 直接触发。
     */
    @GetMapping("/download/{id}")
    public StreamingResponseBody download(@PathVariable Long id,
                           @RequestHeader(value = HttpHeaders.RANGE, required = false) String rangeHeader,
                           HttpServletRequest req,
                           HttpServletResponse resp) throws IOException {
        User user = currentUser(req);
        FileNode node;
        try {
            node = service.checkDownloadPermission(user, id);
        } catch (RuntimeException e) {
            log.warn("[简传] 文件中心下载拒绝: user={} file={} reason={}", user.getUsername(), id, e.getMessage());
            resp.setStatus(HttpServletResponse.SC_FORBIDDEN);
            resp.setContentType("application/json;charset=UTF-8");
            resp.getWriter().write("{\"code\":403,\"msg\":\"" + e.getMessage() + "\"}");
            return null;
        }

        String encodedName;
        try {
            encodedName = URLEncoder.encode(node.getName(), StandardCharsets.UTF_8).replace("+", "%20");
        } catch (Exception e) {
            encodedName = "file";
        }
        String mimeType = node.getMimeType() != null ? node.getMimeType() : MediaType.APPLICATION_OCTET_STREAM_VALUE;
        long fileSize = service.fileSize(node);

        // 公共响应头
        resp.setHeader(HttpHeaders.ACCEPT_RANGES, "bytes");
        resp.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encodedName);
        resp.setHeader(HttpHeaders.CACHE_CONTROL, "private, max-age=3600");
        resp.setContentType(mimeType);

        // ========== Range 请求：返回 206 Partial Content ==========
        if (props.getFileCenter().isSupportRange() && rangeHeader != null && rangeHeader.startsWith("bytes=")) {
            try {
                String range = rangeHeader.substring(6).trim();
                int dash = range.indexOf('-');
                if (dash < 0 || range.indexOf(',') >= 0) throw new NumberFormatException("不支持的 Range 格式");

                long start;
                long end;
                if (dash == 0) {
                    // bytes=-500：取文件末尾 500 字节
                    long suffixLength = Long.parseLong(range.substring(1));
                    if (suffixLength <= 0 || fileSize == 0) throw new IllegalArgumentException("无效的后缀范围");
                    start = Math.max(0, fileSize - suffixLength);
                    end = fileSize - 1;
                } else {
                    start = Long.parseLong(range.substring(0, dash));
                    end = dash == range.length() - 1 ? fileSize - 1 : Long.parseLong(range.substring(dash + 1));
                    if (end >= fileSize) end = fileSize - 1;
                }
                if (start < 0 || start >= fileSize || start > end) {
                    resp.setStatus(HttpServletResponse.SC_REQUESTED_RANGE_NOT_SATISFIABLE);
                    resp.setHeader(HttpHeaders.CONTENT_RANGE, "bytes */" + fileSize);
                    return null;
                }
                long contentLength = end - start + 1;
                resp.setStatus(HttpServletResponse.SC_PARTIAL_CONTENT);
                resp.setHeader(HttpHeaders.CONTENT_RANGE, String.format("bytes %d-%d/%d", start, end, fileSize));
                resp.setContentLengthLong(contentLength);
                final long finalStart = start;
                final long finalLen = contentLength;
                return out -> service.streamRange(node, finalStart, finalLen, out);
            } catch (NumberFormatException e) {
                // 无法解析的 Range 按协议忽略，回退到全量下载
            } catch (IllegalArgumentException e) {
                resp.setStatus(HttpServletResponse.SC_REQUESTED_RANGE_NOT_SATISFIABLE);
                resp.setHeader(HttpHeaders.CONTENT_RANGE, "bytes */" + fileSize);
                return null;
            }
        }

        // ========== 全量下载 ==========
        resp.setContentLengthLong(fileSize);
        return out -> service.streamFull(node, out);
    }

    // ========== 工具 ==========

    private User currentUser(HttpServletRequest req) {
        Object u = req.getAttribute("currentUser");
        if (!(u instanceof User)) throw new RuntimeException("未登录");
        return (User) u;
    }

    private Map<String, Object> ok(Object data) {
        Map<String, Object> r = new HashMap<>();
        r.put("code", 0);
        r.put("data", data);
        return r;
    }
    private Map<String, Object> fail(int code, String msg) {
        Map<String, Object> r = new HashMap<>();
        r.put("code", code);
        r.put("msg", msg);
        return r;
    }

    @Data public static class MkdirDTO { public Long parentId; public String name; public String scope; }
    @Data public static class RenameDTO { public String name; }
    @Data public static class ShareDTO { public List<Long> toUserIds; }
}
