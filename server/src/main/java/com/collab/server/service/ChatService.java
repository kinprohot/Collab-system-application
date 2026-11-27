package com.collab.server.service;

import com.collab.common.dto.chat.ChatHistoryResponse;
import com.collab.common.dto.chat.ChatMessageDto;
import com.collab.common.exception.CollabException;
import com.collab.common.exception.ErrorCode;
import com.collab.common.exception.RoomNotFoundException;
import com.collab.common.validation.InputValidator;
import com.collab.server.model.MessageEntity;
import com.collab.server.repository.MessageRepository;
import com.collab.server.repository.RoomRepository;

import java.util.List;
import java.util.Objects;

/**
 * Validates room membership, persists chat messages, and serves keyset-paginated history.
 */
public final class ChatService {

    private final RoomRepository roomRepository;
    private final MessageRepository messageRepository;

    public ChatService(RoomRepository roomRepository, MessageRepository messageRepository) {
        this.roomRepository = Objects.requireNonNull(roomRepository, "roomRepository");
        this.messageRepository = Objects.requireNonNull(messageRepository, "messageRepository");
    }

    public ChatMessageDto sendMessage(long roomId, long senderId, String rawContent) {
        String content = InputValidator.validateChatContent(rawContent);
        ensureMembership(roomId, senderId);
        MessageEntity saved = messageRepository.save(roomId, senderId, "TEXT", content);
        return toDto(saved);
    }

    public ChatHistoryResponse getHistory(long roomId, long requesterId, Long beforeMessageId, int limit) {
        ensureMembership(roomId, requesterId);
        int clamped = Math.max(1, Math.min(limit <= 0 ? 50 : limit, 100));
        List<MessageEntity> fetched = messageRepository.findBefore(roomId, beforeMessageId, clamped + 1);
        boolean hasMore = fetched.size() > clamped;
        List<MessageEntity> page = hasMore ? fetched.subList(1, fetched.size()) : fetched;
        return new ChatHistoryResponse(roomId, page.stream().map(ChatService::toDto).toList(), hasMore);
    }

    public boolean messageBelongsToRoom(long messageId, long roomId) {
        return messageRepository.existsInRoom(messageId, roomId);
    }

    public void ensureRoomMember(long roomId, long userId) {
        ensureMembership(roomId, userId);
    }

    private void ensureMembership(long roomId, long userId) {
        if (roomRepository.findById(roomId).isEmpty()) {
            throw new RoomNotFoundException(roomId);
        }
        if (!roomRepository.isMember(roomId, userId)) {
            throw new CollabException(ErrorCode.FORBIDDEN, "User must join room before accessing messages");
        }
    }

    private static ChatMessageDto toDto(MessageEntity entity) {
        return new ChatMessageDto(
                entity.id(),
                entity.roomId(),
                entity.senderId(),
                entity.senderUsername(),
                entity.senderDisplayName(),
                entity.messageType(),
                entity.content(),
                entity.createdAt().toEpochMilli()
        );
    }
}
