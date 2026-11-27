package com.collab.common.http;

import com.collab.common.exception.SsrfBlockedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocketFactory;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * SSRF-hardened {@link HttpURLConnection} fetcher executing {@code HEAD -> GET} with manual redirect checks,
 * DNS-pinned socket connections, strict timeouts, MIME filtering, and stream byte limits.
 */
public final class SafeHttpFetcher {

    private static final Logger log = LoggerFactory.getLogger(SafeHttpFetcher.class);
    private static final int MAX_REDIRECTS = 3;
    private static final int DEFAULT_MAX_HTML_BYTES = 524_288;      // 512 KiB
    private static final int DEFAULT_MAX_IMAGE_BYTES = 131_072;     // 128 KiB
    private static final int DEFAULT_CONNECT_TIMEOUT_MS = 3_000;
    private static final int DEFAULT_READ_TIMEOUT_MS = 5_000;

    static {
        // Needed so pinned-IP HTTP connections can pass the original virtual Host header
        System.setProperty("sun.net.http.allowRestrictedHeaders", "true");
    }

    private final SsrfGuard ssrfGuard;
    private final ConnectionOpener connectionOpener;
    private final int maxHtmlBytes;
    private final int maxImageBytes;
    private final int connectTimeoutMs;
    private final int readTimeoutMs;

    public SafeHttpFetcher() {
        this(
                new SsrfGuard(),
                SafeHttpFetcher::openPinnedConnection,
                DEFAULT_MAX_HTML_BYTES,
                DEFAULT_MAX_IMAGE_BYTES,
                DEFAULT_CONNECT_TIMEOUT_MS,
                DEFAULT_READ_TIMEOUT_MS
        );
    }

    public SafeHttpFetcher(
            SsrfGuard ssrfGuard,
            ConnectionOpener connectionOpener,
            int maxHtmlBytes,
            int maxImageBytes,
            int connectTimeoutMs,
            int readTimeoutMs
    ) {
        this.ssrfGuard = Objects.requireNonNull(ssrfGuard, "ssrfGuard");
        this.connectionOpener = Objects.requireNonNull(connectionOpener, "connectionOpener");
        this.maxHtmlBytes = maxHtmlBytes;
        this.maxImageBytes = maxImageBytes;
        this.connectTimeoutMs = connectTimeoutMs;
        this.readTimeoutMs = readTimeoutMs;
    }

    public LinkPreviewResult fetchPreview(String rawUrl) throws IOException {
        URI currentUri = parseStrictUri(rawUrl);
        long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Math.max(readTimeoutMs * 3L, 12_000L));
        HttpResponseData htmlResponse = fetchWithHeadAndRedirects(currentUri, true, maxHtmlBytes, deadlineNanos);
        String html = new String(htmlResponse.body(), StandardCharsets.UTF_8);
        HtmlMetadataParser.ParsedMetadata metadata = HtmlMetadataParser.parse(html, htmlResponse.finalUri());

        byte[] thumbnail = new byte[0];
        if (metadata.ogImageUrl() != null) {
            try {
                HttpResponseData imgResp = fetchWithHeadAndRedirects(
                        parseStrictUri(metadata.ogImageUrl()), false, maxImageBytes, deadlineNanos);
                thumbnail = imgResp.body();
            } catch (IOException | SsrfBlockedException ex) {
                log.debug("Skipping thumbnail fetch for {}: {}", metadata.ogImageUrl(), ex.getMessage());
            }
        }
        return new LinkPreviewResult(
                htmlResponse.finalUri().toString(),
                metadata.title(),
                metadata.description(),
                metadata.ogImageUrl(),
                thumbnail,
                htmlResponse.contentType()
        );
    }

    private HttpResponseData fetchWithHeadAndRedirects(
            URI startUri, boolean expectHtml, int maxBytes, long deadlineNanos) throws IOException {
        URI uri = startUri;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            ensureBeforeDeadline(deadlineNanos);
            SsrfGuard.ValidatedTarget target = ssrfGuard.validateAndResolve(uri);
            String pathAndQuery = buildPathAndQuery(uri);

            HeadCheck head = performHead(target, pathAndQuery, expectHtml, maxBytes);
            if (head.redirectLocation() != null) {
                uri = resolveRedirectUri(uri, head.redirectLocation());
                continue;
            }

            ensureBeforeDeadline(deadlineNanos);
            HttpURLConnection getConn = openConfiguredConnection(target, pathAndQuery, "GET");
            try {
                int status = getConn.getResponseCode();
                if (isRedirect(status)) {
                    String location = getConn.getHeaderField("Location");
                    if (location == null || location.isBlank()) {
                        throw new IOException("Redirect without Location header");
                    }
                    uri = resolveRedirectUri(uri, location);
                    continue;
                }
                if (status < 200 || status >= 300) {
                    throw new IOException("HTTP error status: " + status);
                }
                String contentType = getConn.getContentType();
                validateContentType(contentType, expectHtml);
                long contentLength = getConn.getContentLengthLong();
                if (contentLength > maxBytes) {
                    throw new IOException("Response exceeds max size limit: " + contentLength);
                }
                byte[] body = readBounded(getConn.getInputStream(), maxBytes, deadlineNanos);
                return new HttpResponseData(uri, contentType == null ? "" : contentType, body);
            } finally {
                getConn.disconnect();
            }
        }
        throw new IOException("Exceeded maximum redirect hops (" + MAX_REDIRECTS + ")");
    }

    private HeadCheck performHead(SsrfGuard.ValidatedTarget target, String pathAndQuery,
                                  boolean expectHtml, int maxBytes) throws IOException {
        HttpURLConnection headConn = openConfiguredConnection(target, pathAndQuery, "HEAD");
        try {
            int status = headConn.getResponseCode();
            if (isRedirect(status)) {
                String location = headConn.getHeaderField("Location");
                if (location == null || location.isBlank()) {
                    throw new IOException("HEAD redirect missing Location");
                }
                return new HeadCheck(location);
            }
            if (status == 405 || status == 501) {
                // Server does not support HEAD; fall through to bounded GET
                return new HeadCheck(null);
            }
            if (status < 200 || status >= 300) {
                throw new IOException("HEAD failed with HTTP status: " + status);
            }
            validateContentType(headConn.getContentType(), expectHtml);
            long contentLength = headConn.getContentLengthLong();
            if (contentLength > maxBytes) {
                throw new IOException("HEAD Content-Length exceeds limit: " + contentLength);
            }
            return new HeadCheck(null);
        } finally {
            headConn.disconnect();
        }
    }

    private HttpURLConnection openConfiguredConnection(SsrfGuard.ValidatedTarget target,
                                                     String pathAndQuery, String method) throws IOException {
        HttpURLConnection conn = connectionOpener.open(target, pathAndQuery, method, readTimeoutMs);
        conn.setConnectTimeout(connectTimeoutMs);
        conn.setReadTimeout(readTimeoutMs);
        conn.setInstanceFollowRedirects(false);
        conn.setRequestProperty("User-Agent", "CollabSystem-LinkPreview/1.0");
        conn.setRequestProperty("Accept", "text/html,application/xhtml+xml,image/*;q=0.8");
        return conn;
    }

    private static HttpURLConnection openPinnedConnection(SsrfGuard.ValidatedTarget target,
                                                          String pathAndQuery, String method,
                                                          int timeoutMs) throws IOException {
        if ("https".equals(target.scheme())) {
            String hostForUri = target.host().contains(":") && !target.host().startsWith("[")
                    ? "[" + target.host() + "]" : target.host();
            URI uri = URI.create("https://" + hostForUri + ":" + target.port() + pathAndQuery);
            HttpsURLConnection https = (HttpsURLConnection) uri.toURL().openConnection(Proxy.NO_PROXY);
            https.setRequestMethod(method);
            https.setSSLSocketFactory(new PinnedAddressSslSocketFactory(
                    (SSLSocketFactory) SSLSocketFactory.getDefault(),
                    target.pinnedAddress(),
                    timeoutMs
            ));
            return https;
        }
        String ipLiteral = formatIpForUrl(target.pinnedAddress());
        URI pinnedUri = URI.create("http://" + ipLiteral + ":" + target.port() + pathAndQuery);
        HttpURLConnection http = (HttpURLConnection) pinnedUri.toURL().openConnection(Proxy.NO_PROXY);
        http.setRequestMethod(method);
        String hostForHeader = target.host().contains(":") && !target.host().startsWith("[")
                ? "[" + target.host() + "]" : target.host();
        String hostHeader = target.port() == 80 ? hostForHeader : hostForHeader + ":" + target.port();
        http.setRequestProperty("Host", hostHeader);
        return http;
    }

    private static void validateContentType(String contentType, boolean expectHtml) throws IOException {
        if (contentType == null || contentType.isBlank()) {
            throw new IOException("Missing Content-Type header");
        }
        String lower = contentType.toLowerCase();
        if (expectHtml) {
            if (!lower.contains("text/html") && !lower.contains("application/xhtml+xml")) {
                throw new IOException("Unsupported Content-Type for link preview: " + contentType);
            }
        } else if (!lower.startsWith("image/")) {
            throw new IOException("Unsupported image Content-Type: " + contentType);
        }
    }

    private static byte[] readBounded(InputStream is, int maxBytes, long deadlineNanos) throws IOException {
        if (is == null) {
            return new byte[0];
        }
        try (InputStream in = is; ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int total = 0;
            int read;
            while ((read = in.read(buf)) != -1) {
                ensureBeforeDeadline(deadlineNanos);
                total += read;
                if (total > maxBytes) {
                    throw new IOException("Response stream exceeded max byte limit: " + maxBytes);
                }
                baos.write(buf, 0, read);
            }
            return baos.toByteArray();
        }
    }

    private static void ensureBeforeDeadline(long deadlineNanos) throws IOException {
        if (System.nanoTime() > deadlineNanos) {
            throw new IOException("Link preview fetch exceeded overall wall-clock deadline");
        }
    }

    private static URI parseStrictUri(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new SsrfBlockedException("URL must not be blank");
        }
        try {
            return URI.create(rawUrl.trim());
        } catch (IllegalArgumentException ex) {
            throw new SsrfBlockedException("Invalid URL syntax", ex);
        }
    }

    private static URI resolveRedirectUri(URI current, String location) {
        try {
            return current.resolve(location.trim());
        } catch (IllegalArgumentException ex) {
            throw new SsrfBlockedException("Malformed redirect location", ex);
        }
    }

    private static boolean isRedirect(int status) {
        return status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
    }

    private static String buildPathAndQuery(URI uri) {
        String path = (uri.getRawPath() == null || uri.getRawPath().isEmpty()) ? "/" : uri.getRawPath();
        String query = uri.getRawQuery();
        return query == null ? path : path + "?" + query;
    }

    private static String formatIpForUrl(InetAddress addr) {
        String hostAddress = addr.getHostAddress();
        return hostAddress.contains(":") ? "[" + hostAddress + "]" : hostAddress;
    }

    @FunctionalInterface
    public interface ConnectionOpener {
        HttpURLConnection open(SsrfGuard.ValidatedTarget target, String pathAndQuery, String method, int timeoutMs)
                throws IOException;
    }

    private record HeadCheck(String redirectLocation) {
    }

    private record HttpResponseData(URI finalUri, String contentType, byte[] body) {
    }

    private static final class PinnedAddressSslSocketFactory extends SSLSocketFactory {
        private final SSLSocketFactory delegate;
        private final InetAddress pinnedAddress;
        private final int connectTimeoutMs;

        private PinnedAddressSslSocketFactory(SSLSocketFactory delegate, InetAddress pinnedAddress, int connectTimeoutMs) {
            this.delegate = delegate;
            this.pinnedAddress = pinnedAddress;
            this.connectTimeoutMs = connectTimeoutMs;
        }

        @Override
        public String[] getDefaultCipherSuites() {
            return delegate.getDefaultCipherSuites();
        }

        @Override
        public String[] getSupportedCipherSuites() {
            return delegate.getSupportedCipherSuites();
        }

        @Override
        public Socket createSocket() throws IOException {
            // Prevents HttpsClient from falling back to unpinned system DNS resolution
            return new Socket(Proxy.NO_PROXY) {
                @Override
                public void connect(SocketAddress endpoint, int timeout) throws IOException {
                    int targetPort = endpoint instanceof InetSocketAddress isa ? isa.getPort() : 443;
                    int effectiveTimeout = timeout > 0 ? timeout : connectTimeoutMs;
                    super.connect(new InetSocketAddress(pinnedAddress, targetPort), effectiveTimeout);
                }
            };
        }

        @Override
        public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
            if (s.getRemoteSocketAddress() instanceof InetSocketAddress isa
                    && !pinnedAddress.equals(isa.getAddress())) {
                throw new SsrfBlockedException("TLS socket peer deviated from pinned IP");
            }
            return delegate.createSocket(s, host, port, autoClose);
        }

        @Override
        public Socket createSocket(String host, int port) throws IOException {
            Socket tcp = new Socket();
            tcp.connect(new InetSocketAddress(pinnedAddress, port), connectTimeoutMs);
            return delegate.createSocket(tcp, host, port, true);
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
            Socket tcp = new Socket();
            tcp.bind(new InetSocketAddress(localHost, localPort));
            tcp.connect(new InetSocketAddress(pinnedAddress, port), connectTimeoutMs);
            return delegate.createSocket(tcp, host, port, true);
        }

        @Override
        public Socket createSocket(InetAddress host, int port) throws IOException {
            Socket tcp = new Socket(Proxy.NO_PROXY);
            tcp.connect(new InetSocketAddress(pinnedAddress, port), connectTimeoutMs);
            return delegate.createSocket(tcp, pinnedAddress.getHostAddress(), port, true);
        }

        @Override
        public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort)
                throws IOException {
            Socket tcp = new Socket(Proxy.NO_PROXY);
            tcp.bind(new InetSocketAddress(localAddress, localPort));
            tcp.connect(new InetSocketAddress(pinnedAddress, port), connectTimeoutMs);
            return delegate.createSocket(tcp, pinnedAddress.getHostAddress(), port, true);
        }
    }
}
