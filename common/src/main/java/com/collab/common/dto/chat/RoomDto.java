package com.collab.common.dto.chat;

public record RoomDto(
        long id,
        String name,
        String description,
        String multicastIp,
        int multicastPort,
        int onlineCount
) {
}
