package com.collab.common.dto.p2p;

public record FileOfferRequest(
        long roomId,
        Long targetUserId,
        String fileName,
        long fileSize,
        String sha256
) {
}
