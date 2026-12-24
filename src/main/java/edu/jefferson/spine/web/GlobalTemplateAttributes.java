package edu.jefferson.spine.web;

import edu.jefferson.spine.identity.SpineUserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Locale;
import org.springframework.context.MessageSource;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.servlet.resource.ResourceUrlProvider;

/**
 * Exposes a single typed {@link PageContext} model attribute ({@code page}) to all JTE views so
 * templates stay concise and explicitly typed.
 */
@ControllerAdvice
public class GlobalTemplateAttributes {

    private final MessageSource messageSource;
    private final ResourceUrlProvider resourceUrlProvider;
    private final Environment environment;

    public GlobalTemplateAttributes(
            MessageSource messageSource, ResourceUrlProvider resourceUrlProvider, Environment environment) {
        this.messageSource = messageSource;
        this.resourceUrlProvider = resourceUrlProvider;
        this.environment = environment;
    }

    @ModelAttribute("page")
    public PageContext pageContext(HttpServletRequest request, Locale locale) {
        CsrfToken csrf = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        SpineUserPrincipal currentUser =
                auth != null && auth.getPrincipal() instanceof SpineUserPrincipal principal ? principal : null;
        boolean devActive = environment.acceptsProfiles(Profiles.of("dev"));
        return new PageContext(
                new SpringLocalizationSupport(messageSource, locale),
                csrf,
                new AssetUrlHelper(resourceUrlProvider),
                currentUser,
                devActive);
    }
}
