package com.collab.common.dto.chat;

public record LinkPreviewRequest(long roomId, long messageId, String url) {
}
