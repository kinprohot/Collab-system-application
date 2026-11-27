package com.collab.common.http;

import java.util.Arrays;

/**
 * Immutable HTTP link preview extraction result.
 */
public record LinkPreviewResult(
        String finalUrl,
        String title,
        String description,
        String ogImageUrl,
        byte[] thumbnailBytes,
        String contentType
) {
    public LinkPreviewResult {
        thumbnailBytes = thumbnailBytes == null ? new byte[0] : Arrays.copyOf(thumbnailBytes, thumbnailBytes.length);
    }
}
