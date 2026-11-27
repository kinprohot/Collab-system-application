package com.collab.common.http;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.net.URI;

/**
 * Extracts bounded title, description, and og:image metadata from HTML using Jsoup.
 */
public final class HtmlMetadataParser {

    private static final int MAX_TITLE_LEN = 200;
    private static final int MAX_DESC_LEN = 400;

    private HtmlMetadataParser() {
    }

    public static ParsedMetadata parse(String html, URI baseUri) {
        if (html == null || html.isBlank()) {
            return new ParsedMetadata(baseUri.getHost(), "", null);
        }
        Document doc = Jsoup.parse(html, baseUri.toString());
        String ogTitle = metaContent(doc, "meta[property=og:title]");
        String docTitle = doc.title();
        String title = firstNonBlank(ogTitle, docTitle, baseUri.getHost());

        String ogDesc = metaContent(doc, "meta[property=og:description]");
        String metaDesc = metaContent(doc, "meta[name=description]");
        String twitterDesc = metaContent(doc, "meta[name=twitter:description]");
        String description = firstNonBlank(ogDesc, metaDesc, twitterDesc, "");

        String ogImage = metaContent(doc, "meta[property=og:image]");
        String resolvedImage = resolveOptionalUrl(baseUri, ogImage);
        return new ParsedMetadata(
                truncate(normalizeWhitespace(title), MAX_TITLE_LEN),
                truncate(normalizeWhitespace(description), MAX_DESC_LEN),
                resolvedImage
        );
    }

    private static String metaContent(Document doc, String selector) {
        Element el = doc.selectFirst(selector);
        return el == null ? "" : el.attr("content");
    }

    private static String resolveOptionalUrl(URI baseUri, String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            URI resolved = baseUri.resolve(raw.trim());
            String scheme = resolved.getScheme();
            if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
                return resolved.toString();
            }
            return null;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate;
            }
        }
        return "";
    }

    private static String normalizeWhitespace(String value) {
        return value.replaceAll("[\\p{Cntrl}&&[^\r\n\t]]", " ").replaceAll("\\s+", " ").trim();
    }

    private static String truncate(String value, int maxLen) {
        if (value.length() <= maxLen) {
            return value;
        }
        return value.substring(0, maxLen - 3) + "...";
    }

    public record ParsedMetadata(String title, String description, String ogImageUrl) {
    }
}
