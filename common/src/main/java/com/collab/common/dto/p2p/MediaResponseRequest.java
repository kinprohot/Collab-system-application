package com.collab.common.dto.p2p;

public record MediaResponseRequest(String callId, long roomId, long callerId, boolean accepted) {
}
