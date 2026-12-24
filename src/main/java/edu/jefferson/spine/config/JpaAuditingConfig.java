package edu.jefferson.spine.config;

import edu.jefferson.spine.identity.SpineUserPrincipal;
import java.util.Optional;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.AuditorAware;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Enables Spring Data JPA row-level metadata auditing ({@code created_at}, {@code updated_at},
 * {@code created_by}, {@code updated_by}).
 *
 * <p><strong>Data Provenance:</strong> Local PostgreSQL auditing metadata derived from the current
 * server-side {@link SecurityContextHolder} principal, defaulting to {@code "system"} outside an
 * authenticated request.
 */
@Configuration
@EnableJpaAuditing
public class JpaAuditingConfig {

    /**
     * Resolves the current actor subject for JPA {@code @CreatedBy} and {@code @LastModifiedBy}
     * fields.
     *
     * @return {@link AuditorAware} yielding {@link SpineUserPrincipal#actorSubject()}, the
     *     authentication name, or {@code "system"} when unauthenticated
     */
    @Bean
    public AuditorAware<String> auditorAware() {
        return () -> {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth == null || !auth.isAuthenticated()) {
                return Optional.of("system");
            }
            Object principal = auth.getPrincipal();
            if (principal instanceof SpineUserPrincipal spinePrincipal) {
                return Optional.of(spinePrincipal.actorSubject());
            }
            String name = auth.getName();
            if (name == null || name.isBlank() || "anonymousUser".equals(name)) {
                return Optional.of("system");
            }
            return Optional.of(name);
        };
    }
}
