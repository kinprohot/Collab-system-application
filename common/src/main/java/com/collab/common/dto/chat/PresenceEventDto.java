package com.collab.common.dto.chat;

import com.collab.common.dto.auth.UserSummaryDto;

import java.util.List;

public record PresenceEventDto(long roomId, List<UserSummaryDto> onlineUsers) {
    public PresenceEventDto {
        onlineUsers = onlineUsers == null ? List.of() : List.copyOf(onlineUsers);
    }
}
