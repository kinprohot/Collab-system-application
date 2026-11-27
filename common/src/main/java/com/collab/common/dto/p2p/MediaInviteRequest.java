package com.collab.common.dto.p2p;

public record MediaInviteRequest(long roomId, Long targetUserId, boolean voice, boolean screenShare) {
}
