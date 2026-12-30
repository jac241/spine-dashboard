package edu.jefferson.spine.web.presenter;

import edu.jefferson.spine.config.MyChartProperties;
import edu.jefferson.spine.config.OutpatientProperties;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Shared web-layer formatter converting raw clinical timestamps, addresses, phone numbers, and
 * PreCheck-In flags into display-safe strings and links for JTE presenters.
 *
 * <p><strong>Data Provenance:</strong> Pure presentation helper configured from
 * {@link OutpatientProperties#clinicTimezone()} and {@link MyChartProperties#safePortalUrl()}.
 * Stores no patient PHI and performs no network or database calls.
 */
@Component
public class ClinicalDisplayFormatter {

    private static final DateTimeFormatter BANNER_DATE_FORMAT = DateTimeFormatter.ofPattern("MMMM d", Locale.US);
    private static final DateTimeFormatter VISIT_DATE_TIME_FORMAT =
            DateTimeFormatter.ofPattern("MMM d · h:mm a z", Locale.US);
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US);
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("h:mm a", Locale.US);

    private final ZoneId clinicZone;
    private final MyChartProperties myChartProperties;

    /**
     * Creates the shared clinical display formatter.
     *
     * @param outpatientProperties outpatient config providing the clinic display timezone
     * @param myChartProperties optional external MyChart PreCheck-In portal URL config
     */
    public ClinicalDisplayFormatter(OutpatientProperties outpatientProperties, MyChartProperties myChartProperties) {
        this.clinicZone = outpatientProperties.clinicTimezone();
        this.myChartProperties = myChartProperties;
    }

    /**
     * Formats an instant as a month-and-day banner date in the clinic timezone (e.g.,
     * {@code January 6}).
     *
     * @param instant instant to format
     * @return formatted banner date string
     */
    public String formatBannerDate(Instant instant) {
        return BANNER_DATE_FORMAT.format(ZonedDateTime.ofInstant(instant, clinicZone));
    }

    /**
     * Formats an upcoming appointment instant with timezone (e.g., {@code Jan 6 · 10:30 AM EST}).
     *
     * @param instant instant to format
     * @return formatted date/time string in the clinic timezone
     */
    public String formatVisitDateTime(Instant instant) {
        return VISIT_DATE_TIME_FORMAT.format(ZonedDateTime.ofInstant(instant, clinicZone));
    }

    /**
     * Formats a historical or referral instant as a calendar date in the clinic timezone (e.g.,
     * {@code Dec 18, 2026}).
     *
     * @param instant instant to format
     * @return formatted date string in the clinic timezone
     */
    public String formatDate(Instant instant) {
        return DATE_FORMAT.format(ZonedDateTime.ofInstant(instant, clinicZone));
    }

    /**
     * Formats a clinic-local calendar date (e.g., {@code Dec 18, 2026}).
     *
     * @param date clinic-local date to format
     * @return formatted date string
     */
    public String formatDate(LocalDate date) {
        return DATE_FORMAT.format(date);
    }

    /**
     * Formats a clinic-local calendar date with an optional clock time (e.g.,
     * {@code Dec 18, 2026 · 10:30 AM} when timed, or {@code Dec 18, 2026} when timeless).
     *
     * @param date clinic-local date to format
     * @param time optional clinic-local time, or {@code null} to omit time cleanly
     * @return formatted date or date-and-time string
     */
    public String formatDateWithOptionalTime(LocalDate date, @Nullable LocalTime time) {
        String formattedDate = DATE_FORMAT.format(date);
        return time != null ? formattedDate + " · " + TIME_FORMAT.format(time) : formattedDate;
    }

    /**
     * Returns the printable mailing address for an in-person visit with a physical street line, or
     * {@code null} for telehealth visits or locations lacking a street address.
     *
     * @param streetAddress raw street address line(s)
     * @param formattedAddress raw formatted full mailing address
     * @param telehealth {@code true} when telehealth/video indicators are present
     * @return printable display address, or {@code null} when suppressed
     */
    public @Nullable String resolveDisplayAddress(
            @Nullable String streetAddress, @Nullable String formattedAddress, boolean telehealth) {
        if (telehealth || !hasText(streetAddress)) {
            return null;
        }
        return hasText(formattedAddress) ? formattedAddress : streetAddress;
    }

    /**
     * Builds a Google Maps search link for a resolved printable address, or {@code null} when no
     * physical address is present.
     *
     * @param displayAddress resolved printable address
     * @return encoded Google Maps URL, or {@code null}
     */
    public @Nullable String buildMapsUrl(@Nullable String displayAddress) {
        if (displayAddress == null || displayAddress.isBlank()) {
            return null;
        }
        return "https://maps.google.com/?q=" + URLEncoder.encode(displayAddress, StandardCharsets.UTF_8);
    }

    /**
     * Strips formatting characters from a phone number for safe use in {@code tel:} links.
     *
     * @param phone raw phone number string
     * @return dialable digits (preserving {@code +}), or {@code null} when blank or non-dialable
     */
    public @Nullable String sanitizePhoneHref(@Nullable String phone) {
        if (phone == null || phone.isBlank()) {
            return null;
        }
        String digits = phone.replaceAll("[^0-9+]", "");
        return digits.isBlank() ? null : digits;
    }

    /**
     * Resolves the configured safe external MyChart PreCheck-In URL when PreCheck-In is eligible.
     *
     * @param showPreCheckIn {@code true} when the visit status allows PreCheck-In
     * @return configured safe portal URL, or {@code null} for plain-text hint fallback
     */
    public @Nullable String resolvePreCheckInUrl(boolean showPreCheckIn) {
        return showPreCheckIn ? myChartProperties.safePortalUrl() : null;
    }

    private static boolean hasText(@Nullable String value) {
        return value != null && !value.isBlank();
    }
}
