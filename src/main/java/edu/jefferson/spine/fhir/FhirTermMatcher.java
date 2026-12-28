package edu.jefferson.spine.fhir;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Reusable case-insensitive term matcher shared across FHIR visit and referral classifiers.
 *
 * <p><strong>Data Provenance:</strong> Pure in-memory text matching helper operating on configured
 * classification terms and transient FHIR summary strings. Performs no network or database access
 * and stores no patient data.
 *
 * <p><strong>Matching Rules:</strong> Short tokens of length {@code <= 3} (such as {@code "PT"} or
 * {@code "OT"}) and abbreviations containing non-alphanumeric punctuation (such as {@code "PM&R"})
 * match using alphanumeric word boundaries ({@code (?<![\p{Alnum}])...(?![\p{Alnum}])}) to prevent
 * false positives inside longer words such as {@code "Optometry"}, {@code "Total"}, or
 * {@code "Other"}. Longer plain-text terms perform case-insensitive substring matching.
 */
public final class FhirTermMatcher {

    private final String lowerTerm;
    private final @Nullable Pattern boundaryPattern;

    private FhirTermMatcher(String lowerTerm, @Nullable Pattern boundaryPattern) {
        this.lowerTerm = lowerTerm;
        this.boundaryPattern = boundaryPattern;
    }

    /**
     * Compiles a single non-blank term into an immutable matcher.
     *
     * <p><strong>Preconditions:</strong> {@code rawTerm} must be non-blank.
     *
     * @param rawTerm term to match case-insensitively
     * @return compiled {@link FhirTermMatcher}
     * @throws IllegalArgumentException if {@code rawTerm} is blank
     */
    public static FhirTermMatcher of(String rawTerm) {
        String trimmed = rawTerm.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("Term must not be blank");
        }
        if (trimmed.length() <= 3 || hasNonAlnumTokenPunctuation(trimmed)) {
            Pattern pattern = Pattern.compile("(?i)(?<![\\p{Alnum}])" + Pattern.quote(trimmed) + "(?![\\p{Alnum}])");
            return new FhirTermMatcher(trimmed.toLowerCase(Locale.ROOT), pattern);
        }
        return new FhirTermMatcher(trimmed.toLowerCase(Locale.ROOT), null);
    }

    /**
     * Compiles a list of terms, trimming entries and discarding blanks.
     *
     * @param terms configured terms list
     * @return immutable list of compiled matchers
     */
    public static List<FhirTermMatcher> compile(List<String> terms) {
        if (terms.isEmpty()) {
            return List.of();
        }
        return terms.stream()
                .filter(t -> t != null && !t.isBlank())
                .map(FhirTermMatcher::of)
                .toList();
    }

    /**
     * Returns whether any compiled matcher matches any non-blank candidate string.
     *
     * @param matchers compiled matchers
     * @param candidates candidate FHIR strings to inspect
     * @return {@code true} if at least one matcher matches at least one candidate
     */
    public static boolean matchesAny(List<FhirTermMatcher> matchers, List<String> candidates) {
        if (matchers.isEmpty() || candidates.isEmpty()) {
            return false;
        }
        for (String candidate : candidates) {
            if (candidate == null || candidate.isBlank()) {
                continue;
            }
            for (FhirTermMatcher matcher : matchers) {
                if (matcher.matches(candidate)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Returns whether any configured ID matches {@code candidate} case-insensitively after trimming.
     *
     * @param configuredIds exact ID allowlist
     * @param candidate candidate FHIR resource ID, or {@code null}
     * @return {@code true} on exact case-insensitive match
     */
    public static boolean matchesExactId(List<String> configuredIds, @Nullable String candidate) {
        if (configuredIds.isEmpty() || candidate == null || candidate.isBlank()) {
            return false;
        }
        String trimmed = candidate.trim();
        for (String id : configuredIds) {
            if (id.equalsIgnoreCase(trimmed)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tests whether this matcher matches {@code candidate}.
     *
     * @param candidate non-null candidate string
     * @return {@code true} when matched
     */
    public boolean matches(String candidate) {
        if (boundaryPattern != null) {
            return boundaryPattern.matcher(candidate).find();
        }
        return candidate.toLowerCase(Locale.ROOT).contains(lowerTerm);
    }

    private static boolean hasNonAlnumTokenPunctuation(String term) {
        return term.indexOf('&') >= 0 && term.indexOf(' ') < 0;
    }
}
