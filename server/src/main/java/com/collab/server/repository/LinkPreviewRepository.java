package com.collab.server.repository;

import com.collab.server.model.LinkPreviewEntity;

import java.time.Instant;
import java.util.Optional;

public interface LinkPreviewRepository {
    Optional<LinkPreviewEntity> findFreshByUrlHash(String urlHash, Instant now);

    void upsert(LinkPreviewEntity entity);
}
