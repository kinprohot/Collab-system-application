package com.collab.server.repository;

import com.collab.server.model.MessageEntity;

import java.util.List;

/**
 * Persistence contract for room chat messages and cursor pagination.
 */
public interface MessageRepository {
    MessageEntity save(long roomId, long senderId, String messageType, String content);

    List<MessageEntity> findBefore(long roomId, Long beforeMessageId, int limit);

    default boolean existsInRoom(long messageId, long roomId) {
        return true;
    }
}
