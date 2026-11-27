package com.collab.common.dto.chat;

public record ChatMessageDto(
        long id,
        long roomId,
        long senderId,
        String senderUsername,
        String senderDisplayName,
        String messageType,
        String content,
        long createdAtEpochMs
) {
}
