package com.collab.common.dto.p2p;

public record PeerEndpointDto(
        long userId,
        String username,
        String host,
        int p2pTcpPort,
        int udpVoicePort,
        int udpScreenPort
) {
}
