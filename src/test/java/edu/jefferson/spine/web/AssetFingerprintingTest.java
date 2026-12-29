package edu.jefferson.spine.web;

import static org.assertj.core.api.Assertions.assertThat;

import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import edu.jefferson.spine.support.JsoupAssertions;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Verifies production content-hash asset fingerprinting across HTML links, CSS {@code url(...)}
 * rewrites, favicons, HTTP compression config, and long-lived {@code Cache-Control} headers.
 */
class AssetFingerprintingTest extends AbstractWebIntegrationTest {

    private static final Pattern HASHED_CSS = Pattern.compile("^/css/app-[0-9a-f]{32}\\.css$");
    private static final Pattern HASHED_JS = Pattern.compile("^/js/app-[0-9a-f]{32}\\.js$");
    private static final Pattern HASHED_FONT = Pattern.compile("/fonts/[^\"')]+-[0-9a-f]{32}\\.woff2");
    private static final Pattern HASHED_SELECT_SVG = Pattern.compile("(?:/css/)?select-chevron-[0-9a-f]{32}\\.svg");

    @Autowired
    private Environment environment;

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

        String cssBody = cssResult.getResponse().getContentAsString();
        Matcher fontMatcher = HASHED_FONT.matcher(cssBody);
        assertThat(fontMatcher.find())
                .as("CSS must rewrite relative font url(...) references to hashed /fonts/* paths")
                .isTrue();

        Matcher svgMatcher = HASHED_SELECT_SVG.matcher(cssBody);
        assertThat(svgMatcher.find())
                .as("CSS must rewrite select-chevron.svg to a fingerprinted path")
                .isTrue();
        String svgRef = svgMatcher.group();
        String svgUri = svgRef.startsWith("/css/") ? svgRef : "/css/" + svgRef;
        assertThat(mockMvc.get().uri(svgUri)).hasStatusOk();

        assertThat(mockMvc.get().uri("/favicon.ico")).hasStatusOk();
        assertThat(mockMvc.get().uri("/favicon.svg")).hasStatusOk();

        assertThat(environment.getProperty("server.compression.enabled")).isEqualTo("true");
        assertThat(environment.getProperty("server.compression.min-response-size"))
                .isEqualTo("1KB");
        assertThat(environment.getProperty("server.compression.additional-mime-types"))
                .contains("image/svg+xml");
    }
}
