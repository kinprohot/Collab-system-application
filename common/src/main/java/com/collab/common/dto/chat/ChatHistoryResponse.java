package com.collab.common.dto.chat;

import java.util.List;

public record ChatHistoryResponse(long roomId, List<ChatMessageDto> messages, boolean hasMore) {
    public ChatHistoryResponse {
        messages = messages == null ? List.of() : List.copyOf(messages);
    }
}
