package com.collab.common.dto.p2p;

public record MulticastInfoDto(
        long roomId,
        long presenterId,
        String presenterUsername,
        String title,
        String multicastIp,
        int multicastPort,
        boolean active
) {
}
