package edu.jefferson.spine.web;

import edu.jefferson.spine.config.DemoProperties;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Locale;
import org.springframework.context.MessageSource;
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
    private final DemoProperties demoProperties;

    public GlobalTemplateAttributes(
            MessageSource messageSource, ResourceUrlProvider resourceUrlProvider, DemoProperties demoProperties) {
        this.messageSource = messageSource;
        this.resourceUrlProvider = resourceUrlProvider;
        this.demoProperties = demoProperties;
    }

    @ModelAttribute("page")
    public PageContext pageContext(HttpServletRequest request, Locale locale) {
        CsrfToken csrf = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        SpineUserPrincipal currentUser =
                auth != null && auth.getPrincipal() instanceof SpineUserPrincipal principal ? principal : null;
        return new PageContext(
                new SpringLocalizationSupport(messageSource, locale),
                csrf,
                new AssetUrlHelper(resourceUrlProvider),
                currentUser,
                demoProperties.enabled());
    }
}
