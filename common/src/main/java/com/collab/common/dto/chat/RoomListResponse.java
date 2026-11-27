package com.collab.common.dto.chat;

import java.util.List;

public record RoomListResponse(List<RoomDto> rooms) {
    public RoomListResponse {
        rooms = rooms == null ? List.of() : List.copyOf(rooms);
    }
}
