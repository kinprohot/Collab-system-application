package com.collab.common.http;

import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;

class HtmlMetadataParserTest {

    @Test
    void parse_fallsBackToTitleAndSanitizesUnsafeImageSchemes() {
        String html = """
                <html><head>
                  <title>  Java   Networking  </title>
                  <meta name="description" content="Sockets &amp; RMI guide">
                  <meta property="og:image" content="javascript:alert(1)">
                </head></html>
                """;
        HtmlMetadataParser.ParsedMetadata meta = HtmlMetadataParser.parse(
                html, URI.create("https://docs.example.com/guide"));

        assertThat(meta.title()).isEqualTo("Java Networking");
        assertThat(meta.description()).isEqualTo("Sockets & RMI guide");
        assertThat(meta.ogImageUrl()).isNull();
    }

    @Test
    void parse_handlesBlankHtmlGracefully() {
        HtmlMetadataParser.ParsedMetadata meta = HtmlMetadataParser.parse(
                "   ", URI.create("https://example.org/"));
        assertThat(meta.title()).isEqualTo("example.org");
        assertThat(meta.description()).isEmpty();
    }
}
