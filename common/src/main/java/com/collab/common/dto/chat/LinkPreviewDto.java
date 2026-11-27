package com.collab.common.dto.chat;

public record LinkPreviewDto(
        long roomId,
        long messageId,
        String url,
        String title,
        String description,
        String ogImageUrl,
        String thumbnailBase64
) {
}
