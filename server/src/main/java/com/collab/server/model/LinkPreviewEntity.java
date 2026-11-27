package com.collab.server.model;

import java.time.Instant;
import java.util.Arrays;

public record LinkPreviewEntity(
        String urlHash,
        String normalizedUrl,
        String title,
        String description,
        String ogImageUrl,
        byte[] thumbnailBlob,
        String contentType,
        Instant fetchedAt,
        Instant expiresAt
) {
    public LinkPreviewEntity {
        thumbnailBlob = thumbnailBlob == null ? new byte[0] : Arrays.copyOf(thumbnailBlob, thumbnailBlob.length);
    }
}
