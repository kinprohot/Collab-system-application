package com.collab.common.dto.p2p;

public record FileCancelRequest(String transferId, long roomId, String reason) {
}
