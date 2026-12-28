package com.fuzstar.backend.forum.service;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import org.commonmark.Extension;
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.safety.Safelist;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Strict jsoup-based rich-text sanitizer for forum topics, posts, and drafts.
 * Supports dual formats: HTML (TipTap/ProseMirror/Slate/Quill) and MARKDOWN.
 */
public final class ForumRichTextSanitizer {

    public static final String FORMAT_HTML = "HTML";
    public static final String FORMAT_MARKDOWN = "MARKDOWN";
    private static final Set<String> SUPPORTED_FORMATS = Set.of(FORMAT_HTML, FORMAT_MARKDOWN);

    private static final Safelist RICH_TEXT_SAFELIST = new Safelist()
            .addTags(
                    "p", "br", "hr",
                    "h1", "h2", "h3", "h4", "h5", "h6",
                    "strong", "b", "em", "i", "u", "s", "del", "ins", "mark", "sub", "sup", "small",
                    "blockquote", "pre", "code",
                    "ul", "ol", "li",
                    "table", "thead", "tbody", "tr", "th", "td",
                    "details", "summary",
                    "figure", "figcaption",
                    "span", "div", "a", "img"
            )
            .addAttributes("a", "href", "title")
            .addAttributes("img", "src", "alt", "title", "width", "height", "data-media-id")
            .addAttributes("th", "colspan", "rowspan", "align")
            .addAttributes("td", "colspan", "rowspan", "align")
            .addAttributes("code", "class")
            .addAttributes("pre", "class")
            .addAttributes("span", "class", "data-mention-id")
            .addAttributes("div", "class", "data-embed-type", "data-embed-id")
            .addAttributes("details", "open")
            .addProtocols("a", "href", "http", "https")
            .addProtocols("img", "src", "http", "https");

    private static final Document.OutputSettings OUTPUT_SETTINGS = new Document.OutputSettings()
            .prettyPrint(false);

    private static final List<Extension> MARKDOWN_EXTENSIONS = List.of(
            TablesExtension.create(),
            StrikethroughExtension.create()
    );
    private static final Parser MARKDOWN_PARSER = Parser.builder()
            .extensions(MARKDOWN_EXTENSIONS)
            .build();
    private static final HtmlRenderer MARKDOWN_RENDERER = HtmlRenderer.builder()
            .extensions(MARKDOWN_EXTENSIONS)
            .escapeHtml(true)
            .build();

    private ForumRichTextSanitizer() {
    }

    public static String normalizeFormat(String format) {
        if (format == null || format.isBlank()) {
            return FORMAT_MARKDOWN;
        }
        String norm = format.trim().toUpperCase(Locale.ROOT);
        if (!SUPPORTED_FORMATS.contains(norm)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "Unsupported contentFormat: " + format + " (allowed: HTML, MARKDOWN)");
        }
        return norm;
    }

    /**
     * Sanitizes rich-text HTML using a strict safelist, strips forbidden tags/attributes/protocols,
     * normalizes external links with rel="noopener noreferrer nofollow" target="_blank",
     * and optionally restricts <img> hosts.
     */
    public static SanitizedContent sanitizeHtml(String rawHtml, int maxLength, List<String> allowedImageHosts) {
        String input = rawHtml == null ? "" : rawHtml.trim();
        if (input.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "content is required");
        }
        if (input.length() > maxLength) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "content exceeds maximum length");
        }
        return sanitizeFragment(FORMAT_HTML, input, input, allowedImageHosts, true);
    }

    /**
     * Renders CommonMark (+ GFM tables &amp; strikethrough) to HTML with raw HTML escaped,
     * then runs the rendered HTML through the strict jsoup safelist sanitizer.
     */
    public static SanitizedContent renderMarkdownToSafeHtml(String rawMarkdown, int maxLength,
                                                            List<String> allowedImageHosts) {
        String input = rawMarkdown == null ? "" : rawMarkdown.trim();
        if (input.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "content is required");
        }
        if (input.length() > maxLength) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "content exceeds maximum length");
        }
        Node document = MARKDOWN_PARSER.parse(input);
        String rendered = MARKDOWN_RENDERER.render(document);
        return sanitizeFragment(FORMAT_MARKDOWN, input, rendered, allowedImageHosts, false);
    }

    private static SanitizedContent sanitizeFragment(String format, String rawStored, String htmlCandidate,
                                                     List<String> allowedImageHosts, boolean rejectEmpty) {
        String cleaned = Jsoup.clean(htmlCandidate, "", RICH_TEXT_SAFELIST, OUTPUT_SETTINGS);
        Document doc = Jsoup.parseBodyFragment(cleaned);
        doc.outputSettings(OUTPUT_SETTINGS);

        boolean hasExternalLink = false;
        for (Element a : doc.select("a[href]")) {
            String href = a.attr("href").trim();
            if (isHttpUrl(href)) {
                hasExternalLink = true;
                a.attr("target", "_blank");
                a.attr("rel", "noopener noreferrer nofollow");
            } else {
                a.removeAttr("href");
            }
        }

        Set<String> hostAllowlist = allowedImageHosts == null ? Set.of()
                : allowedImageHosts.stream()
                .map(s -> s == null ? "" : s.trim().toLowerCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .collect(java.util.stream.Collectors.toSet());

        boolean hasImage = false;
        for (Element img : doc.select("img")) {
            String src = img.attr("src").trim();
            if (!isHttpUrl(src)) {
                img.remove();
                continue;
            }
            if (!hostAllowlist.isEmpty()) {
                String host = extractHost(src);
                if (host == null || hostAllowlist.stream().noneMatch(h -> host.equals(h) || host.endsWith("." + h))) {
                    img.remove();
                    continue;
                }
            }
            img.attr("loading", "lazy");
            hasImage = true;
        }

        // Remove unsafe class names (keep simple syntax/editor tokens only)
        for (Element el : doc.select("[class]")) {
            String safeCls = el.className().replaceAll("[^a-zA-Z0-9_\\- ]", "").trim();
            if (safeCls.isEmpty()) {
                el.removeAttr("class");
            } else {
                el.attr("class", safeCls);
            }
        }

        String plainText = doc.body().text().trim();
        if (rejectEmpty && plainText.isEmpty() && !hasImage) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "content must not be empty");
        }
        String finalHtml = doc.body().html();
        if (!hasExternalLink && (plainText.contains("http://") || plainText.contains("https://"))) {
            hasExternalLink = true;
        }
        if (FORMAT_MARKDOWN.equals(format) && (rawStored.contains("http://") || rawStored.contains("https://"))) {
            hasExternalLink = true;
        }
        return new SanitizedContent(format, rawStored, finalHtml, plainText, hasExternalLink);
    }

    public static String extractQuoteExcerpt(String contentFormat, String content, int maxChars) {
        if (content == null || content.isBlank()) {
            return "";
        }
        String text = FORMAT_HTML.equalsIgnoreCase(contentFormat)
                ? Jsoup.parseBodyFragment(content).text().trim()
                : content.trim();
        return text.length() > maxChars ? text.substring(0, maxChars) : text;
    }

    private static boolean isHttpUrl(String url) {
        try {
            URI uri = URI.create(url);
            String scheme = uri.getScheme();
            return scheme != null && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    && uri.getHost() != null && !uri.getHost().isBlank();
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static String extractHost(String url) {
        try {
            String host = URI.create(url).getHost();
            return host == null ? null : host.toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public record SanitizedContent(
            String format,
            String rawStored,
            String safeHtml,
            String plainText,
            boolean containsExternalLink
    ) {}
}
