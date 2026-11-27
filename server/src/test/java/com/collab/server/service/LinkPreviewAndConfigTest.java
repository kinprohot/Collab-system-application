package com.collab.server.service;

import com.collab.common.config.AppConfig;
import com.collab.common.crypto.Sha256Util;
import com.collab.common.exception.CollabException;
import com.collab.common.http.DnsResolver;
import com.collab.common.http.SafeHttpFetcher;
import com.collab.common.http.SsrfGuard;
import com.collab.server.config.DataSourceFactory;
import com.collab.server.model.LinkPreviewEntity;
import com.collab.server.repository.LinkPreviewRepository;
import com.collab.server.repository.RoomRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.net.InetAddress;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LinkPreviewAndConfigTest {

    @Mock
    private LinkPreviewRepository previewRepo;
    @Mock
    private RoomRepository roomRepo;

    @Test
    void linkPreviewService_servesFreshCacheAndRejectsNonMember() throws Exception {
        Instant now = Instant.parse("2026-11-27T00:00:00Z");
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        SafeHttpFetcher fetcher = new SafeHttpFetcher(
                new SsrfGuard(DnsResolver.system()),
                (t, p, m, to) -> null,
                1024, 1024, 1000, 1000
        );
        LinkPreviewService service = new LinkPreviewService(previewRepo, roomRepo, fetcher, clock);

        when(roomRepo.isMember(1L, 99L)).thenReturn(false);
        assertThatThrownBy(() -> service.fetchOrGetCached(1L, 5L, 99L, "https://example.com"))
                .isInstanceOf(CollabException.class);

        when(roomRepo.isMember(1L, 2L)).thenReturn(true);
        String url = "https://example.com/docs";
        String hash = Sha256Util.sha256Hex(url);
        when(previewRepo.findFreshByUrlHash(hash, now)).thenReturn(Optional.of(new LinkPreviewEntity(
                hash, url, "Cached Docs", "Fast response", null,
                new byte[]{1, 2, 3}, "text/html", now.minusSeconds(30), now.plusSeconds(600))));

        var dto = service.fetchOrGetCached(1L, 5L, 2L, url);
        assertThat(dto.title()).isEqualTo("Cached Docs");
        assertThat(dto.thumbnailBase64()).isNotBlank();
    }

    @Test
    void dataSourceFactory_failsFastWithoutRequiredDbConfig() {
        AppConfig missing = new AppConfig(Map.of("DB_URL", "jdbc:mysql://127.0.0.1:3306/collab_db"));
        assertThatThrownBy(() -> DataSourceFactory.create(missing))
                .isInstanceOf(IllegalStateException.class);
        assertThat(InetAddress.getLoopbackAddress()).isNotNull();
    }
}
