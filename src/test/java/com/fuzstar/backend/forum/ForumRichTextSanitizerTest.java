package com.fuzstar.backend.forum;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.forum.service.ForumRichTextSanitizer;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ForumRichTextSanitizerTest {

    @Test
    void sanitizeHtmlShouldStripXssAndPreserveSafeRichText() {
        String dirty = "<h2>Fursuit Guide</h2>"
                + "<p><strong>Hello</strong> <em>furry</em> <mark>world</mark>!</p>"
                + "<script>alert(1)</script>"
                + "<iframe src=\"https://evil.example\"></iframe>"
                + "<img src=\"https://cdn.fuzstar.org/pic.webp\" onerror=\"alert(2)\" data-media-id=\"123\" />"
                + "<img src=\"javascript:alert(3)\" />"
                + "<a href=\"https://example.com/guide\" onclick=\"steal()\">Guide</a>"
                + "<a href=\"javascript:void(0)\">Bad</a>"
                + "<details><summary>Spoiler</summary><p>Secret</p></details>"
                + "<table><thead><tr><th>Part</th></tr></thead><tbody><tr><td>Head</td></tr></tbody></table>"
                + "<span class=\"mention\" data-mention-id=\"99\">@fox</span>";

        ForumRichTextSanitizer.SanitizedContent result =
                ForumRichTextSanitizer.sanitizeHtml(dirty, 20000, List.of());

        assertThat(result.format()).isEqualTo("HTML");
        assertThat(result.safeHtml())
                .contains("<h2>Fursuit Guide</h2>")
                .contains("<strong>Hello</strong>")
                .contains("<mark>world</mark>")
                .contains("data-media-id=\"123\"")
                .contains("loading=\"lazy\"")
                .contains("rel=\"noopener noreferrer nofollow\"")
                .contains("target=\"_blank\"")
                .contains("<details>")
                .contains("<table>")
                .contains("data-mention-id=\"99\"")
                .doesNotContain("<script")
                .doesNotContain("<iframe")
                .doesNotContain("onerror")
                .doesNotContain("onclick")
                .doesNotContain("javascript:");
        assertThat(result.containsExternalLink()).isTrue();
        assertThat(result.plainText()).contains("Fursuit Guide").contains("Hello furry world!");
    }

    @Test
    void sanitizeHtmlShouldEnforceImageHostAllowlistAndRejectEmptyHtml() {
        String html = "<p>Pic</p><img src=\"https://allowed.fuzstar.org/a.png\"><img src=\"https://evil.org/b.png\">";
        ForumRichTextSanitizer.SanitizedContent result =
                ForumRichTextSanitizer.sanitizeHtml(html, 5000, List.of("fuzstar.org"));
        assertThat(result.safeHtml()).contains("allowed.fuzstar.org").doesNotContain("evil.org");

        assertThatThrownBy(() -> ForumRichTextSanitizer.sanitizeHtml("<p><br></p><script>alert(1)</script>", 5000, List.of()))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> ForumRichTextSanitizer.normalizeFormat("BB_CODE"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void extractQuoteExcerptShouldStripHtmlTags() {
        String excerpt = ForumRichTextSanitizer.extractQuoteExcerpt("HTML", "<p><strong>Hi</strong> there!</p>", 140);
        assertThat(excerpt).isEqualTo("Hi there!");
    }

    @Test
    void renderMarkdownToSafeHtmlShouldRenderGfmAndEscapeRawHtml() {
        String md = "# Title\n\n"
                + "**Bold** ~~old~~ [Guide](https://example.com) and <script>alert(1)</script>\n\n"
                + "| Part | Cost |\n| --- | --- |\n| Head | 100 |\n\n"
                + "![pic](https://cdn.fuzstar.org/a.webp) ![bad](https://evil.org/b.webp)";

        ForumRichTextSanitizer.SanitizedContent result =
                ForumRichTextSanitizer.renderMarkdownToSafeHtml(md, 20000, List.of("fuzstar.org"));

        assertThat(result.format()).isEqualTo("MARKDOWN");
        assertThat(result.rawStored()).isEqualTo(md.trim());
        assertThat(result.safeHtml())
                .contains("<h1>Title</h1>")
                .contains("<strong>Bold</strong>")
                .contains("<del>old</del>")
                .contains("<table>")
                .contains("target=\"_blank\"")
                .contains("rel=\"noopener noreferrer nofollow\"")
                .contains("cdn.fuzstar.org/a.webp")
                .contains("loading=\"lazy\"")
                .doesNotContain("evil.org")
                .doesNotContain("<script>");
        assertThat(result.containsExternalLink()).isTrue();
    }
}
