package com.collab.server.model;

import java.time.Instant;

public record MessageEntity(
        long id,
        long roomId,
        long senderId,
        String senderUsername,
        String senderDisplayName,
        String messageType,
        String content,
        Instant createdAt
) {
}
