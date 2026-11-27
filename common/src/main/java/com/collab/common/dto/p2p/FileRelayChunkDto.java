package com.collab.common.dto.p2p;

public record FileRelayChunkDto(
        String transferId,
        long roomId,
        long targetUserId,
        byte opCode,
        long offset,
        String dataBase64
) {
}
