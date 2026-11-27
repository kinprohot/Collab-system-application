package com.collab.server.model;

import java.time.Instant;

public record FileTransferEntity(
        String transferId,
        long roomId,
        long senderId,
        Long receiverId,
        String fileName,
        long fileSize,
        String sha256Hash,
        String status,
        long bytesTransferred,
        Instant updatedAt
) {
}
