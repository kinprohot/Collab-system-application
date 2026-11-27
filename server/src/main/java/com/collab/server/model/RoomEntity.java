package com.collab.server.model;

import java.time.Instant;

public record RoomEntity(
        long id,
        String name,
        String description,
        String multicastIp,
        int multicastPort,
        long createdBy,
        Instant createdAt
) {
}
