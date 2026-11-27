package com.collab.common.protocol.tcp;

import java.util.Objects;
import java.util.UUID;

/**
 * Canonical TCP control/chat message envelope transported inside a length-prefixed frame.
 */
public record PacketEnvelope(
        int version,
        MessageType type,
        String requestId,
        long timestampEpochMs,
        String sessionToken,
        String payloadJson
) {
    public PacketEnvelope {
        Objects.requireNonNull(type, "type");
        if (version <= 0) {
            throw new IllegalArgumentException("version must be positive");
        }
        requestId = (requestId == null || requestId.isBlank()) ? UUID.randomUUID().toString() : requestId;
        sessionToken = (sessionToken == null) ? "" : sessionToken;
        payloadJson = (payloadJson == null || payloadJson.isBlank()) ? "{}" : payloadJson;
    }

    public static PacketEnvelope of(MessageType type, String sessionToken, Object payload) {
        return new PacketEnvelope(
                TcpFrameCodec.VERSION,
                type,
                UUID.randomUUID().toString(),
                System.currentTimeMillis(),
                sessionToken,
                payload == null ? "{}" : JsonCodec.toJson(payload)
        );
    }

    public static PacketEnvelope replyTo(String requestId, MessageType type, Object payload) {
        return new PacketEnvelope(
                TcpFrameCodec.VERSION,
                type,
                requestId,
                System.currentTimeMillis(),
                "",
                payload == null ? "{}" : JsonCodec.toJson(payload)
        );
    }

    public <T> T payloadAs(Class<T> clazz) {
        return JsonCodec.fromJson(payloadJson, clazz);
    }
}
