package edu.jefferson.spine.fhir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * Unit tests verifying {@link FhirCallContext} token-presence invariants and redaction.
 */
class FhirCallContextTest {

    @Test
    void epicContextStoresTokenAndRedactsToString() {
        FhirCallContext context = FhirCallContext.epic("super-secret-epic-token");

        assertThat(context.dataSource()).isEqualTo(FhirDataSource.EPIC);
        assertThat(context.requireBearerToken()).isEqualTo("super-secret-epic-token");
        assertThat(context.toString())
                .contains("EPIC")
                .contains("[REDACTED]")
                .doesNotContain("super-secret-epic-token");
    }

    @Test
    void epicContextRejectsBlankTokens() {
        assertThatThrownBy(() -> FhirCallContext.epic(""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("non-blank");
        assertThatThrownBy(() -> FhirCallContext.epic("   "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("non-blank");
        assertThatThrownBy(() -> new FhirCallContext(FhirDataSource.EPIC, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("non-blank");
    }

    @Test
    void demoContextHasNullTokenAndRejectsSuppliedToken() {
        FhirCallContext demo = FhirCallContext.demo();

        assertThat(demo.dataSource()).isEqualTo(FhirDataSource.DEMO);
        assertThat(demo.bearerToken()).isNull();
        assertThat(demo.toString()).contains("DEMO").contains("none");
        assertThatThrownBy(demo::requireBearerToken).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new FhirCallContext(FhirDataSource.DEMO, "should-be-rejected"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not carry");
    }
}
