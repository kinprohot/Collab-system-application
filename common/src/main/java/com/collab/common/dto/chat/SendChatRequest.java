package com.collab.common.dto.chat;

public record SendChatRequest(long roomId, String content) {
}
