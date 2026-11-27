package com.collab.common.dto.p2p;

public record MediaInviteEvent(
        String callId,
        long roomId,
        long callerId,
        String callerUsername,
        Long targetUserId,
        boolean voice,
        boolean screenShare,
        String callerIp,
        int callerVoicePort,
        int callerScreenPort
) {
}
