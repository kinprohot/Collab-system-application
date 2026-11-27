package com.collab.common.dto.p2p;

public record FileOfferEvent(
        String transferId,
        long roomId,
        long senderId,
        String senderUsername,
        Long targetUserId,
        String fileName,
        long fileSize,
        String sha256,
        String senderIp,
        int senderP2pTcpPort,
        String transferToken
) {
}
