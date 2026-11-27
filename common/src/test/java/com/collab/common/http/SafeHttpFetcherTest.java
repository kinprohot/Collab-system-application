package com.collab.common.http;

import com.collab.common.exception.SsrfBlockedException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.SSLSocketFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SafeHttpFetcherTest {

    private HttpServer server;
    private int serverPort;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        serverPort = server.getAddress().getPort();
        server.start();
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void fetch_performsHeadThenGetAndParsesMetadataAndThumbnail() throws Exception {
        byte[] tinyPng = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};

        server.createContext("/article", exchange -> {
            if ("HEAD".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.getResponseHeaders().add("Content-Type", "text/html; charset=UTF-8");
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
                return;
            }
            String html = """
                    <html><head>
                    <title>Fallback Title</title>
                    <meta property="og:title" content="Distributed Systems Lecture"/>
                    <meta property="og:description" content="TCP, UDP &amp; RMI overview"/>
                    <meta property="og:image" content="/thumb.png"/>
                    </head><body><p>Body</p></body></html>
                    """;
            byte[] bytes = html.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/html; charset=UTF-8");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });

        server.createContext("/thumb.png", exchange -> {
            if ("HEAD".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.getResponseHeaders().add("Content-Type", "image/png");
                exchange.getResponseHeaders().add("Content-Length", String.valueOf(tinyPng.length));
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
                return;
            }
            exchange.getResponseHeaders().add("Content-Type", "image/png");
            exchange.sendResponseHeaders(200, tinyPng.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(tinyPng);
            }
        });

        SafeHttpFetcher fetcher = createTestFetcherRoutingPublicHostToLocalServer();
        LinkPreviewResult result = fetcher.fetchPreview("http://preview.example.org/article");

        assertThat(result.title()).isEqualTo("Distributed Systems Lecture");
        assertThat(result.description()).isEqualTo("TCP, UDP & RMI overview");
        assertThat(result.ogImageUrl()).isEqualTo("http://preview.example.org/thumb.png");
        assertThat(result.thumbnailBytes()).isEqualTo(tinyPng);
    }

    @Test
    void fetch_blocksRedirectToInternalMetadataIp() {
        server.createContext("/redir", exchange -> {
            exchange.getResponseHeaders().add("Location", "http://169.254.169.254/latest/meta-data/");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });

        SafeHttpFetcher fetcher = createTestFetcherRoutingPublicHostToLocalServer();
        assertThatThrownBy(() -> fetcher.fetchPreview("http://preview.example.org/redir"))
                .isInstanceOf(SsrfBlockedException.class);
    }

    @Test
    void fetch_rejectsNonHtmlAndCapsOversizedStream() {
        server.createContext("/binary.zip", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/zip");
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });

        server.createContext("/huge", exchange -> {
            if ("HEAD".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.getResponseHeaders().add("Content-Type", "text/html");
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
                return;
            }
            byte[] payload = ("<html><head><title>Big</title></head><body>" + "A".repeat(4096) + "</body></html>")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/html");
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(payload);
            }
        });

        SafeHttpFetcher fetcher = createTestFetcherRoutingPublicHostToLocalServer(512);
        assertThatThrownBy(() -> fetcher.fetchPreview("http://preview.example.org/binary.zip"))
                .isInstanceOf(IOException.class);

        assertThatThrownBy(() -> fetcher.fetchPreview("http://preview.example.org/huge"))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("limit");
    }

    @Test
    void fetch_enforcesTimeoutAndTlsSocketPinning() throws Exception {
        server.createContext("/slow-head", exchange -> {
            try {
                Thread.sleep(150L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            exchange.getResponseHeaders().add("Content-Type", "text/html");
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });

        DnsResolver dns = host -> "preview.example.org".equals(host)
                ? new InetAddress[]{InetAddress.getByAddress(host, new byte[]{93, (byte) 184, (byte) 216, 34})}
                : new InetAddress[]{InetAddress.getByName(host)};
        SsrfGuard guard = new SsrfGuard(dns);
        SafeHttpFetcher.ConnectionOpener localOpener = (target, pathAndQuery, method, timeoutMs) -> {
            URI localUri = URI.create("http://127.0.0.1:" + serverPort + pathAndQuery);
            HttpURLConnection conn = (HttpURLConnection) localUri.toURL().openConnection();
            conn.setRequestMethod(method);
            conn.setInstanceFollowRedirects(false);
            return conn;
        };
        SafeHttpFetcher tightTimeoutFetcher = new SafeHttpFetcher(guard, localOpener, 512_000, 131_072, 20, 40);
        assertThatThrownBy(() -> tightTimeoutFetcher.fetchPreview("http://preview.example.org/slow-head"))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Read timed out");

        // Verify PinnedAddressSslSocketFactory rejects mismatched underlying socket peer & routes 0-arg createSocket to pinned IP
        Class<?> factoryClass = Class.forName("com.collab.common.http.SafeHttpFetcher$PinnedAddressSslSocketFactory");
        Constructor<?> ctor = factoryClass.getDeclaredConstructor(SSLSocketFactory.class, InetAddress.class, int.class);
        ctor.setAccessible(true);
        InetAddress pinnedLoopback = InetAddress.getLoopbackAddress();
        SSLSocketFactory pinnedFactory = (SSLSocketFactory) ctor.newInstance(
                (SSLSocketFactory) SSLSocketFactory.getDefault(), pinnedLoopback, 1000);

        try (ServerSocket ss = new ServerSocket(0, 1, pinnedLoopback);
             Socket pinnedClient = pinnedFactory.createSocket()) {
            pinnedClient.connect(new InetSocketAddress("unpinned.invalid", ss.getLocalPort()), 500);
            try (Socket accepted = ss.accept()) {
                assertThat(accepted.isConnected()).isTrue();
            }
        }

        InetAddress otherPinned = InetAddress.getByAddress("public", new byte[]{93, (byte) 184, (byte) 216, 34});
        SSLSocketFactory mismatchedFactory = (SSLSocketFactory) ctor.newInstance(
                (SSLSocketFactory) SSLSocketFactory.getDefault(), otherPinned, 1000);
        try (ServerSocket ss = new ServerSocket(0, 1, pinnedLoopback);
             Socket loopbackSock = new Socket(pinnedLoopback, ss.getLocalPort());
             Socket serverSide = ss.accept()) {
            assertThat(serverSide.isConnected()).isTrue();
            assertThatThrownBy(() -> mismatchedFactory.createSocket(loopbackSock, "preview.example.org", 443, true))
                    .isInstanceOf(SsrfBlockedException.class);
        }
    }

    private SafeHttpFetcher createTestFetcherRoutingPublicHostToLocalServer() {
        return createTestFetcherRoutingPublicHostToLocalServer(524_288);
    }

    private SafeHttpFetcher createTestFetcherRoutingPublicHostToLocalServer(int maxHtmlBytes) {
        DnsResolver dns = host -> {
            if ("preview.example.org".equals(host)) {
                return new InetAddress[]{InetAddress.getByAddress(host, new byte[]{93, (byte) 184, (byte) 216, 34})};
            }
            return new InetAddress[]{InetAddress.getByName(host)};
        };
        SsrfGuard guard = new SsrfGuard(dns);
        SafeHttpFetcher.ConnectionOpener localTestOpener = (target, pathAndQuery, method, timeoutMs) -> {
            URI localUri = URI.create("http://127.0.0.1:" + serverPort + pathAndQuery);
            HttpURLConnection conn = (HttpURLConnection) localUri.toURL().openConnection();
            conn.setRequestMethod(method);
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            return conn;
        };
        return new SafeHttpFetcher(guard, localTestOpener, maxHtmlBytes, 131_072, 2000, 2000);
    }
}
