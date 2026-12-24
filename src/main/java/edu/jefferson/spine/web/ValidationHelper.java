package edu.jefferson.spine.web;

import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;

/**
 * Wraps Spring MVC's {@link BindingResult} for explicit, type-safe validation error rendering
 * inside JTE templates (including HTTP {@code 422} HTMX form partials).
 *
 * <p><strong>Data Provenance:</strong> Request-scoped validation results derived from user form
 * submissions; contains no persisted PHI.
 */
public class ValidationHelper {

    private final @Nullable BindingResult bindingResult;

    public ValidationHelper(@Nullable BindingResult bindingResult) {
        this.bindingResult = bindingResult;
    }

    public static ValidationHelper empty() {
        return new ValidationHelper(null);
    }

    public boolean hasErrors() {
        return bindingResult != null && bindingResult.hasErrors();
    }

    public boolean hasError(String field) {
        return bindingResult != null && bindingResult.hasFieldErrors(field);
    }

    public @Nullable String getError(String field) {
        if (bindingResult == null) {
            return null;
        }
        FieldError error = bindingResult.getFieldError(field);
        return error != null ? error.getDefaultMessage() : null;
    }

    public List<String> getErrors(String field) {
        if (bindingResult == null) {
            return List.of();
        }
        return bindingResult.getFieldErrors(field).stream()
                .map(error -> error.getDefaultMessage() != null ? error.getDefaultMessage() : "Invalid value")
                .toList();
    }
}
