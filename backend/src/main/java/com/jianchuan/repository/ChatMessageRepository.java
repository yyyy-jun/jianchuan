package com.jianchuan.repository;

import com.jianchuan.entity.ChatMessageEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ChatMessageRepository extends JpaRepository<ChatMessageEntity, Long> {
    Optional<ChatMessageEntity> findBySenderIdAndClientMsgId(Long senderId, String clientMsgId);

    @Query("select m from ChatMessageEntity m " +
        "where m.conversationKey = :conversationKey and m.deletedAt is null " +
        "and (:beforeId is null or m.id < :beforeId) order by m.id desc")
    List<ChatMessageEntity> findHistory(@Param("conversationKey") String conversationKey,
                                        @Param("beforeId") Long beforeId,
                                        Pageable pageable);

    /** 解散群聊时清掉该会话的全部历史消息 */
    void deleteByConversationKey(String conversationKey);
}
