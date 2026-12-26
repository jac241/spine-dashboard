package edu.jefferson.spine.config;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.session.web.http.DefaultCookieSerializer;

/**
 * Configures Spring Session HTTP cookie serialization consistently across embedded servlet
 * containers, WAR deployments, and {@code MockMvc} integration tests.
 *
 * <p><strong>Data Provenance:</strong> Issues and reads opaque session identifiers backed strictly
 * by local PostgreSQL tables ({@code spring_session} and {@code spring_session_attributes}). No
 * Epic FHIR R4 API calls, PHI, or OAuth2 tokens are written into session cookies.
 *
 * <p><strong>Preconditions:</strong> Requires {@code server.servlet.session.cookie.*} properties
 * to be configured in {@code application.properties} and profile overrides.
 */
@Configuration(proxyBeanMethods = false)
public class SessionConfig {

    /**
     * Creates a {@code SessionConfig} configuration instance.
     *
     * <p><strong>Data Provenance:</strong> Local Spring configuration bean; stores no patient or
     * clinical data.
     */
    public SessionConfig() {}

    /**
     * Creates the {@link DefaultCookieSerializer} used by Spring Session across all deployment
     * modes.
     *
     * <p><strong>Data Provenance:</strong> Binds local application cookie settings from
     * {@code server.servlet.session.cookie.*} to cookies carrying opaque PostgreSQL session IDs;
     * contains no clinical data or Epic tokens. Incoming Base64-decoded cookie values are validated
     * strictly against RFC 4122 UUID format (matching Spring Session JDBC's default UUID session ID
     * generator) so stale servlet-container hex {@code JSESSIONID} cookies or crafted cookies
     * decoding to NUL ({@code 0x00}) bytes are ignored before querying PostgreSQL.
     *
     * <p><strong>Preconditions:</strong> {@code cookieName} must be a valid HTTP cookie name and
     * {@code sameSite} must match {@code lax}, {@code strict}, or {@code none} case-insensitively.
     *
     * @param cookieName configured session cookie name (defaults to {@code JSESSIONID})
     * @param httpOnly whether the session cookie sets the {@code HttpOnly} flag
     * @param sameSite configured {@code SameSite} attribute ({@code lax}, {@code strict}, or
     *     {@code none})
     * @param secure whether the session cookie sets the {@code Secure} flag
     * @return configured {@link DefaultCookieSerializer} with Base64 encoding enabled and UUID
     *     validation on incoming cookie values
     * @throws IllegalArgumentException if {@code sameSite} is blank or unsupported
     */
    @Bean
    public DefaultCookieSerializer cookieSerializer(
            @Value("${server.servlet.session.cookie.name:JSESSIONID}") String cookieName,
            @Value("${server.servlet.session.cookie.http-only:true}") boolean httpOnly,
            @Value("${server.servlet.session.cookie.same-site:lax}") String sameSite,
            @Value("${server.servlet.session.cookie.secure:true}") boolean secure) {
        DefaultCookieSerializer serializer = new ValidatingUuidCookieSerializer();
        serializer.setCookieName(cookieName);
        serializer.setUseHttpOnlyCookie(httpOnly);
        serializer.setSameSite(normalizeSameSite(sameSite));
        serializer.setUseSecureCookie(secure);
        return serializer;
    }

    private static String normalizeSameSite(String sameSite) {
        String normalized = sameSite.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "lax" -> "Lax";
            case "strict" -> "Strict";
            case "none" -> "None";
            default ->
                throw new IllegalArgumentException(
                        "Unsupported server.servlet.session.cookie.same-site value: " + sameSite);
        };
    }

    private static final class ValidatingUuidCookieSerializer extends DefaultCookieSerializer {

        private static final Pattern UUID_PATTERN =
                Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

        @Override
        public List<String> readCookieValues(HttpServletRequest request) {
            return super.readCookieValues(request).stream()
                    .filter(value -> UUID_PATTERN.matcher(value).matches())
                    .toList();
        }
    }
}
