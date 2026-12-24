package com.jianchuan.service;

import com.jianchuan.config.JianChuanProperties;
import com.jianchuan.entity.FileNode;
import com.jianchuan.entity.FileNode.NodeType;
import com.jianchuan.entity.FileShare;
import com.jianchuan.entity.User;
import com.jianchuan.repository.FileNodeRepository;
import com.jianchuan.repository.FileShareRepository;
import com.jianchuan.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 文件中心业务逻辑
 *
 * <p>核心规则：
 * <ul>
 *   <li>每个用户有自己的"根目录"（parentId=null + ownerId=自己）</li>
 *   <li>目录/文件通过 parentId 组成树，路径不在 DB 里存，遍历取面包屑</li>
 *   <li>文件二进制存到磁盘 fileCenterDir/{userId}/{yyyyMM}/{uuid}_{filename}</li>
 *   <li>分享 = 在 file_share 表加一行 (fileId, fromUserId, toUserId)</li>
 *   <li>"我收到的分享" = 查 file_share where to_user_id=我，再 join file_node</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FileCenterService {

    private final FileNodeRepository nodeRepo;
    private final FileShareRepository shareRepo;
    private final UserRepository userRepo;
    private final JianChuanProperties props;

    // ========== 目录操作 ==========

    /** 新建目录（scope 决定落在私有 / 公开 / 部门空间） */
    public FileNode.FileNodeVO mkdir(User owner, Long parentId, String name, FileNode.Scope scope) {
        if (name == null || name.isBlank()) throw new RuntimeException("目录名不能为空");
        name = name.trim();
        if (name.contains("/") || name.contains("\\")) throw new RuntimeException("目录名不能包含斜杠");
        if (scope == null) scope = FileNode.Scope.PRIVATE;

        Long deptId = null;
        // 校验父目录归属
        if (parentId != null) {
            FileNode parent = nodeRepo.findById(parentId).orElseThrow(() -> new RuntimeException("父目录不存在"));
            if (parent.getType() != NodeType.DIR) throw new RuntimeException("父节点不是目录");
            switch (scope) {
                case PRIVATE -> {
                    if (!parent.getOwnerId().equals(owner.getId())) throw new RuntimeException("不能在别人的目录下建目录");
                }
                case PUBLIC -> {
                    if (parent.getScope() != FileNode.Scope.PUBLIC) throw new RuntimeException("该目录不属于公开文件夹");
                }
                case DEPT -> {
                    requireDept(owner);
                    if (parent.getScope() != FileNode.Scope.DEPT
                        || !Objects.equals(parent.getDeptId(), owner.getGroupId())) {
                        throw new RuntimeException("该目录不属于你所在的部门");
                    }
                    deptId = owner.getGroupId();
                }
            }
        } else if (scope == FileNode.Scope.DEPT) {
            requireDept(owner);
            deptId = owner.getGroupId();
        }

        // 同目录重名校验
        if (sameNameExists(scope, owner, deptId, parentId, name)) {
            throw new RuntimeException("当前目录下已存在同名: " + name);
        }
        FileNode n = new FileNode();
        n.setParentId(parentId);
        n.setName(name);
        n.setType(NodeType.DIR);
        n.setSize(0L);
        n.setOwnerId(owner.getId());
        n.setOwnerName(owner.getNickname() != null ? owner.getNickname() : owner.getUsername());
        n.setScope(scope);
        n.setDeptId(deptId);
        return nodeRepo.save(n).toVO();
    }

    /** 是否已存在同名节点（按可见范围分别判断） */
    private boolean sameNameExists(FileNode.Scope scope, User owner, Long deptId, Long parentId, String name) {
        return switch (scope) {
            case PUBLIC -> nodeRepo.countPublicSameName(scope, parentId, name) > 0;
            case DEPT -> nodeRepo.countDeptSameName(scope, deptId, parentId, name) > 0;
            default -> nodeRepo.existsByOwnerIdAndParentIdAndName(owner.getId(), parentId, name);
        };
    }

    /** 部门空间必须有所属部门 */
    private void requireDept(User user) {
        if (user.getGroupId() == null) throw new RuntimeException("你还没有加入任何部门，暂不能使用部门文件");
    }

    // ========== 文件上传 ==========

    /**
     * 上传文件到文件中心
     *
     * @param owner    上传者
     * @param parentId 目标目录 ID（null = 当前空间根目录）
     * @param file     multipart 文件
     * @param scope    可见范围：PRIVATE / PUBLIC / DEPT
     */
    public FileNode.FileNodeVO upload(User owner, Long parentId, MultipartFile file, FileNode.Scope scope) throws IOException {
        if (file == null || file.isEmpty()) throw new RuntimeException("文件为空");
        if (scope == null) scope = FileNode.Scope.PRIVATE;
        String originalName = file.getOriginalFilename();
        if (originalName == null || originalName.isBlank()) originalName = "unnamed";
        // 去掉路径分隔符（防止 ../../ 攻击）
        originalName = originalName.replaceAll("[/\\\\]+", "_");
        if (originalName.length() > 200) originalName = originalName.substring(originalName.length() - 200);

        Long deptId = null;
        // 校验父目录
        if (parentId != null) {
            FileNode parent = nodeRepo.findById(parentId).orElseThrow(() -> new RuntimeException("父目录不存在"));
            if (parent.getType() != NodeType.DIR) throw new RuntimeException("父节点不是目录");
            switch (scope) {
                case PRIVATE -> {
                    if (!parent.getOwnerId().equals(owner.getId())) throw new RuntimeException("不能上传到别人的目录");
                }
                case PUBLIC -> {
                    if (parent.getScope() != FileNode.Scope.PUBLIC) throw new RuntimeException("该目录不属于公开文件夹");
                }
                case DEPT -> {
                    requireDept(owner);
                    if (parent.getScope() != FileNode.Scope.DEPT
                        || !Objects.equals(parent.getDeptId(), owner.getGroupId())) {
                        throw new RuntimeException("该目录不属于你所在的部门");
                    }
                    deptId = owner.getGroupId();
                }
            }
        } else if (scope == FileNode.Scope.DEPT) {
            requireDept(owner);
            deptId = owner.getGroupId();
        }

        // 同目录重名 → 自动加后缀
        String finalName = originalName;
        int suffix = 1;
        while (sameNameExists(scope, owner, deptId, parentId, finalName)) {
            int dotIdx = originalName.lastIndexOf('.');
            if (dotIdx > 0) {
                finalName = originalName.substring(0, dotIdx) + "(" + suffix + ")" + originalName.substring(dotIdx);
            } else {
                finalName = originalName + "(" + suffix + ")";
            }
            suffix++;
        }

        // 写磁盘：fileCenterDir/{userId}/{yyyyMM}/{uuid}_{filename}
        String yyyyMM = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMM"));
        String uuid = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String relativePath = owner.getId() + "/" + yyyyMM + "/" + uuid + "_" + finalName;
        Path targetPath = Paths.get(props.getFileCenterDir(), relativePath);
        Files.createDirectories(targetPath.getParent());

        // 流式写入，避免大文件撑爆内存
        try (InputStream in = file.getInputStream();
             OutputStream out = Files.newOutputStream(targetPath, StandardOpenOption.CREATE_NEW)) {
            in.transferTo(out);
        }

        FileNode n = new FileNode();
        n.setParentId(parentId);
        n.setName(finalName);
        n.setType(NodeType.FILE);
        n.setSize(file.getSize());
        n.setMimeType(file.getContentType());
        n.setStoragePath(relativePath);
        n.setOwnerId(owner.getId());
        n.setOwnerName(owner.getNickname() != null ? owner.getNickname() : owner.getUsername());
        n.setScope(scope);
        n.setDeptId(deptId);
        FileNode saved = nodeRepo.save(n);
        log.info("[简传] 文件中心上传: user={} file={} size={} path={}",
            owner.getUsername(), finalName, file.getSize(), relativePath);
        return saved.toVO();
    }

    // ========== 列表 ==========

    /** 列出我在某个目录下的所有子节点（仅私有空间） */
    public List<FileNode.FileNodeVO> listMine(User user, Long parentId, String name, String ownerName,
                                              LocalDate startDate, LocalDate endDate) {
        List<FileNode> nodes;
        if (parentId == null) {
            nodes = nodeRepo.findByOwnerIdAndScopeAndParentIdIsNullOrderByTypeDescNameAsc(
                user.getId(), FileNode.Scope.PRIVATE);
        } else {
            // 必须校验这个目录属于当前用户的私有空间
            FileNode parent = nodeRepo.findById(parentId).orElseThrow(() -> new RuntimeException("目录不存在"));
            if (parent.getScope() != FileNode.Scope.PRIVATE || !parent.getOwnerId().equals(user.getId())) {
                throw new RuntimeException("无权访问别人的目录");
            }
            nodes = nodeRepo.findByOwnerIdAndScopeAndParentIdOrderByTypeDescNameAsc(
                user.getId(), FileNode.Scope.PRIVATE, parentId);
        }
        return filterNodes(nodes, name, ownerName, startDate, endDate);
    }

    /** 公开文件夹：所有登录用户可见 */
    public List<FileNode.FileNodeVO> listPublic(Long parentId, String name, String ownerName,
                                                LocalDate startDate, LocalDate endDate) {
        if (parentId != null) {
            FileNode parent = nodeRepo.findById(parentId).orElseThrow(() -> new RuntimeException("目录不存在"));
            if (parent.getType() != NodeType.DIR || parent.getScope() != FileNode.Scope.PUBLIC) {
                throw new RuntimeException("该目录不属于公开文件夹");
            }
        }
        return filterNodes(nodeRepo.findPublicChildren(FileNode.Scope.PUBLIC, parentId),
            name, ownerName, startDate, endDate);
    }

    /** 部门文件夹：仅同一部门的用户可见 */
    public List<FileNode.FileNodeVO> listDept(User user, Long parentId, String name, String ownerName,
                                              LocalDate startDate, LocalDate endDate) {
        requireDept(user);
        if (parentId != null) {
            FileNode parent = nodeRepo.findById(parentId).orElseThrow(() -> new RuntimeException("目录不存在"));
            if (parent.getType() != NodeType.DIR || parent.getScope() != FileNode.Scope.DEPT
                || !Objects.equals(parent.getDeptId(), user.getGroupId())) {
                throw new RuntimeException("该目录不属于你所在的部门");
            }
        }
        return filterNodes(nodeRepo.findDeptChildren(FileNode.Scope.DEPT, user.getGroupId(), parentId),
            name, ownerName, startDate, endDate);
    }

    /**
     * 当前目录组合筛选：文件名、上传人、上传日期范围。
     * 目录始终保留，避免筛选后无法继续进入子目录。
     */
    private List<FileNode.FileNodeVO> filterNodes(List<FileNode> nodes, String name, String ownerName,
                                                  LocalDate startDate, LocalDate endDate) {
        String nameKey = name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
        String ownerKey = ownerName == null ? "" : ownerName.trim().toLowerCase(Locale.ROOT);
        return nodes.stream()
            .filter(n -> {
                if (n.getType() == NodeType.DIR) return true;
                if (!nameKey.isEmpty() && (n.getName() == null
                    || !n.getName().toLowerCase(Locale.ROOT).contains(nameKey))) return false;
                if (!ownerKey.isEmpty() && (n.getOwnerName() == null
                    || !n.getOwnerName().toLowerCase(Locale.ROOT).contains(ownerKey))) return false;
                LocalDateTime created = n.getCreateTime();
                if (startDate != null && (created == null || created.isBefore(startDate.atStartOfDay()))) return false;
                if (endDate != null && (created == null
                    || !created.isBefore(endDate.plusDays(1).atStartOfDay()))) return false;
                return true;
            })
            .map(FileNode::toVO)
            .collect(Collectors.toList());
    }

    /** 我收到的分享列表（带分享者信息） */
    public List<FileNode.FileNodeVO> listSharedToMe(User user) {
        List<FileShare> shares = shareRepo.findByToUserId(user.getId());
        if (shares.isEmpty()) return List.of();
        // 批量查 node
        Map<Long, FileNode> nodeMap = nodeRepo.findAllById(
            shares.stream().map(FileShare::getFileId).toList()
        ).stream().collect(Collectors.toMap(FileNode::getId, n -> n));

        // 批量查 fromUser
        Set<Long> fromIds = shares.stream().map(FileShare::getFromUserId).collect(Collectors.toSet());
        Map<Long, User> fromMap = userRepo.findAllById(fromIds).stream()
            .collect(Collectors.toMap(User::getId, u -> u));

        return shares.stream()
            .map(s -> {
                FileNode n = nodeMap.get(s.getFileId());
                if (n == null) return null;  // 文件已被删
                FileNode.FileNodeVO vo = n.toVO();
                User from = fromMap.get(s.getFromUserId());
                vo.sharedByName = from != null ? (from.getNickname() != null ? from.getNickname() : from.getUsername()) : "已注销";
                return vo;
            })
            .filter(Objects::nonNull)
            .collect(Collectors.toList());
    }

    /** 取面包屑路径（从根到 parentId），支持公开 / 部门空间 */
    public List<FileNode.FileNodeVO> breadcrumb(User user, Long nodeId) {
        LinkedList<FileNode.FileNodeVO> list = new LinkedList<>();
        Long cur = nodeId;
        while (cur != null) {
            FileNode n = nodeRepo.findById(cur).orElse(null);
            if (n == null) break;
            if (!canView(user, n)) break;  // 不能爬到无权访问的目录
            list.addFirst(n.toVO());
            cur = n.getParentId();
        }
        return list;
    }

    /** 当前用户能否查看该节点（私有 / 公开 / 部门） */
    private boolean canView(User user, FileNode n) {
        FileNode.Scope scope = n.getScope() != null ? n.getScope() : FileNode.Scope.PRIVATE;
        return switch (scope) {
            case PUBLIC -> true;
            case DEPT -> user.getGroupId() != null && Objects.equals(user.getGroupId(), n.getDeptId());
            default -> n.getOwnerId().equals(user.getId()) || user.getRole() == User.Role.ADMIN;
        };
    }

    // ========== 分享 ==========

    /** 把文件分享给一批用户 */
    @Transactional
    public void share(User from, Long fileId, List<Long> toUserIds) {
        FileNode file = nodeRepo.findById(fileId).orElseThrow(() -> new RuntimeException("文件不存在"));
        if (!file.getOwnerId().equals(from.getId()) && from.getRole() != User.Role.ADMIN) {
            throw new RuntimeException("只能分享自己的文件");
        }
        if (file.getType() != NodeType.FILE) throw new RuntimeException("只能分享文件，目录暂不支持");
        if (toUserIds == null || toUserIds.isEmpty()) throw new RuntimeException("请选择要分享给谁");
        for (Long toId : toUserIds) {
            if (toId.equals(from.getId())) continue;  // 跳过自己
            if (!userRepo.existsById(toId)) continue;
            if (shareRepo.existsByFileIdAndToUserId(fileId, toId)) continue;  // 已分享过
            FileShare s = new FileShare();
            s.setFileId(fileId);
            s.setFromUserId(from.getId());
            s.setToUserId(toId);
            shareRepo.save(s);
        }
        log.info("[简传] 文件分享: from={} fileId={} to={}", from.getUsername(), fileId, toUserIds);
    }

    /** 查看某文件被我分享给了谁 */
    public List<Map<String, Object>> listSharesOf(User from, Long fileId) {
        FileNode file = nodeRepo.findById(fileId).orElseThrow(() -> new RuntimeException("文件不存在"));
        if (!file.getOwnerId().equals(from.getId()) && from.getRole() != User.Role.ADMIN) {
            throw new RuntimeException("无权查看");
        }
        List<FileShare> shares = shareRepo.findByFileId(fileId);
        if (shares.isEmpty()) return List.of();
        Map<Long, User> userMap = userRepo.findAllById(
            shares.stream().map(FileShare::getToUserId).toList()
        ).stream().collect(Collectors.toMap(User::getId, u -> u));
        return shares.stream().map(s -> {
            Map<String, Object> m = new HashMap<>();
            User to = userMap.get(s.getToUserId());
            m.put("toUserId", s.getToUserId());
            m.put("toUsername", to != null ? to.getUsername() : "已注销");
            m.put("toNickname", to != null ? to.getNickname() : null);
            m.put("createTime", s.getCreateTime());
            return m;
        }).collect(Collectors.toList());
    }

    /** 取消分享 */
    @Transactional
    public void unshare(User from, Long fileId, Long toUserId) {
        FileNode file = nodeRepo.findById(fileId).orElseThrow(() -> new RuntimeException("文件不存在"));
        if (!file.getOwnerId().equals(from.getId()) && from.getRole() != User.Role.ADMIN) {
            throw new RuntimeException("只能取消自己的分享");
        }
        shareRepo.deleteByFileIdAndToUserId(fileId, toUserId);
    }

    // ========== 下载 ==========

    /** 校验当前用户能否下载该文件（owner / 被分享者 / 同部门 / 公开 / 管理员） */
    public FileNode checkDownloadPermission(User user, Long fileId) {
        FileNode file = nodeRepo.findById(fileId).orElseThrow(() -> new RuntimeException("文件不存在"));
        if (file.getType() != NodeType.FILE) throw new RuntimeException("该节点不是文件");
        if (file.getOwnerId().equals(user.getId())) return file;
        if (user.getRole() == User.Role.ADMIN) return file;
        if (shareRepo.existsByFileIdAndToUserId(fileId, user.getId())) return file;
        FileNode.Scope scope = file.getScope() != null ? file.getScope() : FileNode.Scope.PRIVATE;
        if (scope == FileNode.Scope.PUBLIC) return file;
        if (scope == FileNode.Scope.DEPT && user.getGroupId() != null
            && Objects.equals(user.getGroupId(), file.getDeptId())) {
            return file;
        }
        throw new RuntimeException("你没有权限下载这个文件");
    }

    /** 获取磁盘文件实际大小，避免数据库记录与文件状态不一致 */
    public long fileSize(FileNode node) throws IOException {
        return Files.size(resolveFile(node));
    }

    /** 使用 NIO 和可配置的大缓冲区输出完整文件 */
    public void streamFull(FileNode node, OutputStream out) throws IOException {
        Path path = resolveFile(node);
        streamRange(node, 0, Files.size(path), out);
    }

    /** 输出指定区间；实际读取长度严格限制在 length 内 */
    public void streamRange(FileNode node, long start, long length, OutputStream out) throws IOException {
        Path path = resolveFile(node);
        long actualSize = Files.size(path);
        if (start < 0 || length < 0 || start > actualSize || length > actualSize - start) {
            throw new IOException("下载范围超过文件实际大小");
        }

        int bufferSize = Math.max(8192, props.getFileCenter().getDownloadBufferSize());
        byte[] buffer = new byte[bufferSize];
        long remaining = length;
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            channel.position(start);
            while (remaining > 0) {
                int read = channel.read(ByteBuffer.wrap(buffer, 0, (int) Math.min(buffer.length, remaining)));
                if (read < 0) throw new EOFException("文件读取提前结束");
                out.write(buffer, 0, read);
                remaining -= read;
            }
        }
        out.flush();
    }

    private Path resolveFile(FileNode node) throws IOException {
        Path path = Paths.get(props.getFileCenterDir(), node.getStoragePath());
        if (!Files.isRegularFile(path)) throw new IOException("文件在磁盘上不存在，可能已被清理");
        return path;
    }

    // ========== 删除 ==========

    /** 删除节点（文件直接删，目录递归删） */
    @Transactional
    public void delete(User user, Long nodeId) {
        FileNode n = nodeRepo.findById(nodeId).orElseThrow(() -> new RuntimeException("节点不存在"));
        boolean isOwner = n.getOwnerId().equals(user.getId());
        boolean isAdmin = user.getRole() == User.Role.ADMIN;
        if (!isOwner && !isAdmin) throw new RuntimeException("只能删除自己的文件");
        deleteRecursive(n);
    }

    private void deleteRecursive(FileNode n) {
        if (n.getType() == NodeType.DIR) {
            // 递归删子节点（共享空间里子节点可能不是同一个 owner，按 parentId 取）
            List<FileNode> children = nodeRepo.findByParentIdOrderByTypeDescNameAsc(n.getId());
            for (FileNode c : children) deleteRecursive(c);
        } else {
            // 文件：删磁盘 + 删分享关系
            if (n.getStoragePath() != null) {
                try {
                    Path p = Paths.get(props.getFileCenterDir(), n.getStoragePath());
                    Files.deleteIfExists(p);
                } catch (IOException e) {
                    log.warn("[简传] 删除磁盘文件失败: {} - {}", n.getStoragePath(), e.getMessage());
                }
            }
            shareRepo.deleteByFileId(n.getId());
        }
        nodeRepo.deleteById(n.getId());
    }

    /** 重命名 */
    public FileNode.FileNodeVO rename(User user, Long nodeId, String newName) {
        if (newName == null || newName.isBlank()) throw new RuntimeException("名称不能为空");
        newName = newName.trim();
        if (newName.contains("/") || newName.contains("\\")) throw new RuntimeException("名称不能包含斜杠");
        FileNode n = nodeRepo.findById(nodeId).orElseThrow(() -> new RuntimeException("节点不存在"));
        if (!n.getOwnerId().equals(user.getId()) && user.getRole() != User.Role.ADMIN) {
            throw new RuntimeException("只能重命名自己的文件");
        }
        // 同目录重名检查（共享空间按可见范围判重）
        if (!newName.equals(n.getName())) {
            FileNode.Scope sc = n.getScope() != null ? n.getScope() : FileNode.Scope.PRIVATE;
            boolean dup = switch (sc) {
                case PUBLIC -> nodeRepo.countPublicSameName(sc, n.getParentId(), newName) > 0;
                case DEPT -> nodeRepo.countDeptSameName(sc, n.getDeptId(), n.getParentId(), newName) > 0;
                default -> nodeRepo.existsByOwnerIdAndParentIdAndName(n.getOwnerId(), n.getParentId(), newName);
            };
            if (dup) throw new RuntimeException("当前目录下已存在同名: " + newName);
        }
        n.setName(newName);
        n.setUpdateTime(LocalDateTime.now());
        return nodeRepo.save(n).toVO();
    }
}
