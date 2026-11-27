package com.collab.common.dto.p2p;

public record MediaResponseEvent(
        String callId,
        long roomId,
        long responderId,
        String responderUsername,
        boolean accepted,
        String responderIp,
        int responderVoicePort,
        int responderScreenPort
) {
}
