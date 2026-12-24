package edu.jefferson.spine.web;

import gg.jte.Content;
import gg.jte.support.LocalizationSupport;
import java.util.Locale;
import java.util.Objects;
import org.springframework.context.MessageSource;

/**
 * Adapts Spring's {@link MessageSource} to JTE's {@link LocalizationSupport} interface so views
 * can render localized strings cleanly without threading {@code MessageSource} into every handler.
 *
 * <p><strong>Data Provenance:</strong> Reads local message bundles ({@code messages.properties}).
 */
public class SpringLocalizationSupport implements LocalizationSupport {

    private final MessageSource messageSource;
    private final Locale locale;

    public SpringLocalizationSupport(MessageSource messageSource, Locale locale) {
        this.messageSource = messageSource;
        this.locale = locale;
    }

    @Override
    public String lookup(String key) {
        return Objects.requireNonNullElse(messageSource.getMessage(key, null, key, locale), key);
    }

    @Override
    public Content localize(String key, Object... params) {
        String text = Objects.requireNonNullElse(messageSource.getMessage(key, params, key, locale), key);
        return output -> output.writeContent(text);
    }
}
