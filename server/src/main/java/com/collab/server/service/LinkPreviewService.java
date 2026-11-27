package com.collab.server.service;

import com.collab.common.crypto.Sha256Util;
import com.collab.common.dto.chat.LinkPreviewDto;
import com.collab.common.exception.CollabException;
import com.collab.common.exception.ErrorCode;
import com.collab.common.http.LinkPreviewResult;
import com.collab.common.http.SafeHttpFetcher;
import com.collab.server.model.LinkPreviewEntity;
import com.collab.server.repository.LinkPreviewRepository;
import com.collab.server.repository.RoomRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;

/**
 * Cache-aside link preview orchestrator delegating HTTP fetching to {@link SafeHttpFetcher}.
 */
public final class LinkPreviewService {

    private static final Logger log = LoggerFactory.getLogger(LinkPreviewService.class);
    private static final Duration CACHE_TTL = Duration.ofHours(24);

    private final LinkPreviewRepository previewRepository;
    private final RoomRepository roomRepository;
    private final SafeHttpFetcher fetcher;
    private final Clock clock;

    public LinkPreviewService(
            LinkPreviewRepository previewRepository,
            RoomRepository roomRepository,
            SafeHttpFetcher fetcher
    ) {
        this(previewRepository, roomRepository, fetcher, Clock.systemUTC());
    }

    public LinkPreviewService(
            LinkPreviewRepository previewRepository,
            RoomRepository roomRepository,
            SafeHttpFetcher fetcher,
            Clock clock
    ) {
        this.previewRepository = Objects.requireNonNull(previewRepository, "previewRepository");
        this.roomRepository = Objects.requireNonNull(roomRepository, "roomRepository");
        this.fetcher = Objects.requireNonNull(fetcher, "fetcher");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public LinkPreviewDto fetchOrGetCached(long roomId, long messageId, long requesterId, String rawUrl)
            throws IOException {
        if (!roomRepository.isMember(roomId, requesterId)) {
            throw new CollabException(ErrorCode.FORBIDDEN, "Must join room before requesting link preview");
        }
        String normalized = rawUrl == null ? "" : rawUrl.trim();
        String urlHash = Sha256Util.sha256Hex(normalized);
        Instant now = clock.instant();

        Optional<LinkPreviewEntity> cached = previewRepository.findFreshByUrlHash(urlHash, now);
        if (cached.isPresent()) {
            LinkPreviewEntity hit = cached.get();
            return toDto(roomId, messageId, normalized, hit.title(), hit.description(),
                    hit.ogImageUrl(), hit.thumbnailBlob());
        }

        LinkPreviewResult fetched = fetcher.fetchPreview(normalized);
        LinkPreviewEntity entity = new LinkPreviewEntity(
                urlHash,
                fetched.finalUrl(),
                fetched.title(),
                fetched.description(),
                fetched.ogImageUrl(),
                fetched.thumbnailBytes(),
                fetched.contentType(),
                now,
                now.plus(CACHE_TTL)
        );
        try {
            previewRepository.upsert(entity);
        } catch (RuntimeException ex) {
            log.warn("Failed to store link preview cache for {}", urlHash, ex);
        }
        return toDto(roomId, messageId, fetched.finalUrl(), fetched.title(), fetched.description(),
                fetched.ogImageUrl(), fetched.thumbnailBytes());
    }

    private static LinkPreviewDto toDto(long roomId, long messageId, String url, String title,
                                        String description, String ogImageUrl, byte[] thumb) {
        String b64 = (thumb == null || thumb.length == 0) ? "" : Base64.getEncoder().encodeToString(thumb);
        return new LinkPreviewDto(roomId, messageId, url, title, description, ogImageUrl, b64);
    }
}
