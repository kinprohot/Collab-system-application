package com.collab.common.dto.p2p;

public record PeerRegisterRequest(int p2pTcpPort, int udpVoicePort, int udpScreenPort) {
}
