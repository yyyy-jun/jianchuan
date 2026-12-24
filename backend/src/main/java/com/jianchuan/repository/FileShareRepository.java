package com.jianchuan.repository;

import com.jianchuan.entity.FileShare;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FileShareRepository extends JpaRepository<FileShare, Long> {

    /** 我收到的所有分享 */
    List<FileShare> findByToUserId(Long toUserId);

    /** 某个文件的所有分享关系（看被分享给了谁） */
    List<FileShare> findByFileId(Long fileId);

    /** 是否已分享 */
    boolean existsByFileIdAndToUserId(Long fileId, Long toUserId);

    /** 取消分享 */
    void deleteByFileIdAndToUserId(Long fileId, Long toUserId);

    /** 删除某文件的所有分享（文件被删除时调用） */
    void deleteByFileId(Long fileId);
}
