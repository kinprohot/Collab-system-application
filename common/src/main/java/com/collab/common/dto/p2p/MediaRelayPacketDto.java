package com.collab.common.dto.p2p;

public record MediaRelayPacketDto(long roomId, Long targetUserId, String kind, String payloadBase64) {
}
