package edu.jefferson.spine.web;

import static org.assertj.core.api.Assertions.assertThat;

import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import edu.jefferson.spine.support.JsoupAssertions;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Verifies production content-hash asset fingerprinting across HTML links, CSS {@code url(...)}
 * rewrites, and long-lived {@code Cache-Control} headers.
 */
class AssetFingerprintingTest extends AbstractWebIntegrationTest {

    private static final Pattern HASHED_CSS = Pattern.compile("^/css/app-[0-9a-f]{32}\\.css$");
    private static final Pattern HASHED_JS = Pattern.compile("^/js/app-[0-9a-f]{32}\\.js$");
    private static final Pattern HASHED_FONT = Pattern.compile("/fonts/[^\"')]+-[0-9a-f]{32}\\.woff2");

    @Test
    void productionServesHashedAssetsAndLongLivedCacheHeaders() throws Exception {
        MvcTestResult page = mockMvc.get().uri("/login").exchange();
        assertThat(page).hasStatusOk();
        Document doc = JsoupAssertions.parseHtml(page.getResponse().getContentAsString());

        String cssHref = doc.select("link[rel=stylesheet]").attr("href");
        String jsSrc = doc.select("script[src*=/js/app]").attr("src");
        assertThat(cssHref).matches(HASHED_CSS);
        assertThat(jsSrc).matches(HASHED_JS);

        MvcTestResult cssResult = mockMvc.get().uri(cssHref).exchange();
        assertThat(cssResult).hasStatusOk();
        assertThat(cssResult.getResponse().getHeader("Cache-Control"))
                .contains("max-age=31536000")
                .contains("public");

        Matcher fontMatcher = HASHED_FONT.matcher(cssResult.getResponse().getContentAsString());
        assertThat(fontMatcher.find())
                .as("CSS must rewrite relative font url(...) references to hashed /fonts/* paths")
                .isTrue();
    }
}
