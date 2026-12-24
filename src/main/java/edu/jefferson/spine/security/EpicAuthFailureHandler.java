package edu.jefferson.spine.security;

import edu.jefferson.spine.audit.AuditEventType;
import edu.jefferson.spine.audit.AuditService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientResponseException;

/**
 * Maps OAuth2/OIDC authentication failures to fixed, non-sensitive error codes for
 * {@code /login?error=<code>} redirects and records {@code LOGIN_FAILURE} in {@code audit_events}.
 *
 * <p><strong>Data Provenance:</strong> Writes allowlisted failure codes to local PostgreSQL table
 * {@code audit_events}; never exposes raw exception messages, tokens, or PHI in redirect URLs or
 * application logs.
 */
@Component
public class EpicAuthFailureHandler implements AuthenticationFailureHandler {

    private static final Logger log = LoggerFactory.getLogger(EpicAuthFailureHandler.class);

    private static final Set<String> SAFE_ERROR_CODES =
            Set.of("access_denied", "missing_patient_context", "fhir_unavailable", "session_expired");

    private final AuditService auditService;

    public EpicAuthFailureHandler(AuditService auditService) {
        this.auditService = auditService;
    }

    @Override
    public void onAuthenticationFailure(
            HttpServletRequest request, HttpServletResponse response, AuthenticationException exception)
            throws IOException {
        String safeCode = toSafeErrorCode(exception);
        String oauthErrorCode = extractSafeOAuthErrorCode(exception);
        String upstreamStatus = extractUpstreamHttpStatus(exception);
        String causeType =
                exception.getCause() != null ? exception.getCause().getClass().getSimpleName() : "none";
        log.warn(
                "Epic OAuth2 authentication failed: safeCode={}, oauthErrorCode={}, exceptionType={}, causeType={}, upstreamStatus={}",
                safeCode,
                oauthErrorCode,
                exception.getClass().getSimpleName(),
                causeType,
                upstreamStatus);
        auditService.record(
                AuditEventType.LOGIN_FAILURE,
                null,
                "anonymous",
                null,
                null,
                null,
                request.getRemoteAddr(),
                Map.of("reasonCode", safeCode));
        response.sendRedirect("/login?error=" + safeCode);
    }

    private static String extractSafeOAuthErrorCode(AuthenticationException exception) {
        if (exception instanceof OAuth2AuthenticationException oauthEx) {
            String code = oauthEx.getError().getErrorCode();
            if (code != null && !code.isBlank() && code.matches("[a-zA-Z0-9_.-]{1,64}")) {
                return code;
            }
        }
        return "none";
    }

    private static String extractUpstreamHttpStatus(Throwable throwable) {
        Throwable cursor = throwable;
        int depth = 0;
        while (cursor != null && depth < 8) {
            if (cursor instanceof RestClientResponseException responseEx) {
                return String.valueOf(responseEx.getStatusCode().value());
            }
            cursor = cursor.getCause();
            depth++;
        }
        return "none";
    }

    /**
     * Maps any Spring Security authentication exception to a strict allowlisted redirect code.
     *
     * @param exception authentication failure
     * @return allowlisted non-sensitive error code
     */
    public static String toSafeErrorCode(AuthenticationException exception) {
        if (exception instanceof OAuth2AuthenticationException oauthEx) {
            String code = oauthEx.getError().getErrorCode();
            if (code != null && SAFE_ERROR_CODES.contains(code)) {
                return code;
            }
        }
        return "auth_failed";
    }
}
