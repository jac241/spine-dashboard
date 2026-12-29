package edu.jefferson.spine.physicaltherapy;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Unit tests verifying the closed 8-value {@link PhysicalTherapyModality} enum catalog and strict parsing.
 */
class PhysicalTherapyModalityTest {

    @Test
    void exposesClosedEightValueCatalogIncludingUnsure() {
        assertThat(PhysicalTherapyModality.values())
                .containsExactly(
                        PhysicalTherapyModality.MCKENZIE_EXTENSION_CORE,
                        PhysicalTherapyModality.LUMBAR_STABILIZATION,
                        PhysicalTherapyModality.MANUAL_THERAPY_TRACTION,
                        PhysicalTherapyModality.NERVE_GLIDING_SCIATIC,
                        PhysicalTherapyModality.AQUATIC_THERAPY,
                        PhysicalTherapyModality.DRY_NEEDLING_SOFT_TISSUE,
                        PhysicalTherapyModality.OTHER_HOME_PROGRAM,
                        PhysicalTherapyModality.UNSURE);
        assertThat(PhysicalTherapyModality.UNSURE.displayLabel()).isEqualTo("Unsure");
        assertThat(PhysicalTherapyModality.MCKENZIE_EXTENSION_CORE.displayLabel())
                .isEqualTo("McKenzie Extension & Core");
    }

    @Test
    void parsesKnownNamesAndRejectsUnknownOrBlankValues() {
        assertThat(PhysicalTherapyModality.fromName("unsure")).contains(PhysicalTherapyModality.UNSURE);
        assertThat(PhysicalTherapyModality.fromName(" AQUATIC_THERAPY "))
                .contains(PhysicalTherapyModality.AQUATIC_THERAPY);
        assertThat(PhysicalTherapyModality.fromName("")).isEmpty();
        assertThat(PhysicalTherapyModality.fromName("   ")).isEmpty();
        assertThat(PhysicalTherapyModality.fromName(null)).isEmpty();
        assertThat(PhysicalTherapyModality.fromName("UNKNOWN_MODALITY")).isEmpty();
    }
}
