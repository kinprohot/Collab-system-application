package com.collab.common.dto.chat;

public record ChatHistoryRequest(long roomId, Long beforeMessageId, int limit) {
}
