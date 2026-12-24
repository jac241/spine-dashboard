package edu.jefferson.spine.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/**
 * Jsoup HTML parsing and assertion helpers for server-rendered JTE {@code MockMvcTester} tests.
 */
public final class JsoupAssertions {

    private JsoupAssertions() {}

    public static Document parseHtml(String html) {
        return Jsoup.parse(html);
    }

    public static void assertNoExternalCdnAssets(Document doc) {
        for (Element el : doc.select("script[src], link[href]")) {
            String url = el.hasAttr("src") ? el.attr("src") : el.attr("href");
            assertThat(url)
                    .as("Asset URL should be application-local, not external CDN")
                    .doesNotContain("cdn.tailwindcss.com")
                    .doesNotContain("fonts.googleapis.com")
                    .doesNotContain("fonts.gstatic.com")
                    .doesNotContain("unpkg.com")
                    .doesNotContain("jsdelivr.net");
        }
    }
}
