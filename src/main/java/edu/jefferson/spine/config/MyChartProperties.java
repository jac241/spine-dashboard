package edu.jefferson.spine.config;

import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * External MyChart portal configuration used to decide whether booked visits render an external
 * PreCheck-In link or calm non-link text.
 *
 * <p><strong>Data Provenance:</strong> Bound from application configuration
 * ({@code spine.mychart.*}) and environment variables. Blank by default to avoid double-login
 * prompts inside mobile MyChart WebViews.
 *
 * @param portalUrl optional {@code http://} or {@code https://} URL for MyChart PreCheck-In
 */
@ConfigurationProperties(prefix = "spine.mychart")
public record MyChartProperties(@Nullable String portalUrl) {

    /**
     * Returns whether a valid {@code http://} or {@code https://} MyChart portal URL is
     * configured.
     *
     * @return {@code true} when {@link #safePortalUrl()} is non-null
     */
    public boolean hasPortalUrl() {
        return safePortalUrl() != null;
    }

    /**
     * Returns the trimmed MyChart portal URL only if it uses an {@code http://} or
     * {@code https://} scheme; otherwise returns {@code null} to prevent unsafe link schemes.
     *
     * @return safe external portal URL, or {@code null} when blank or invalid
     */
    public @Nullable String safePortalUrl() {
        if (portalUrl == null || portalUrl.isBlank()) {
            return null;
        }
        String trimmed = portalUrl.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.startsWith("https://") || lower.startsWith("http://")) {
            return trimmed;
        }
        return null;
    }
}
