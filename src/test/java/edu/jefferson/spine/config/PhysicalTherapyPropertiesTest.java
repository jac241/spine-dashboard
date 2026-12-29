package edu.jefferson.spine.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/**
 * Unit tests verifying {@link PhysicalTherapyProperties} default binding, override binding, and
 * normalization of invalid numeric or blank values.
 */
class PhysicalTherapyPropertiesTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withUserConfiguration(TestConfig.class);

    @Test
    void bindsProductionDefaults() {
        contextRunner.run(context -> {
            PhysicalTherapyProperties props = context.getBean(PhysicalTherapyProperties.class);
            assertThat(props.lookbackDays()).isEqualTo(180);
            assertThat(props.completedPageSize()).isEqualTo(5);
            assertThat(props.schedulingPhone()).isEqualTo("1-800-JEFF-NOW");
            assertThat(props.schedulingPhoneHref()).isEqualTo("18005333669");
            assertThat(props.classification().departmentNames())
                    .containsExactly("Physical Therapy", "PT", "Moss-Magee");
            assertThat(props.classification().locationIds()).isEmpty();
            assertThat(props.classification().specialties()).containsExactly("Physical Therapy", "PT");
            assertThat(props.classification().serviceTypes()).containsExactly("Physical Therapy", "PT");
            assertThat(props.classification().practitionerIds()).isEmpty();
            assertThat(props.classification().practitionerNames()).isEmpty();
            assertThat(props.classification().referralKeywords())
                    .containsExactly("Physical Therapy", "PT", "Moss-Magee", "Physiotherapy");
            assertThat(props.classification().exclusions())
                    .containsExactly("Occupational Therapy", "OT", "Physical Medicine", "PM&R", "PMR", "Physiatry");
            assertThat(props.classification().telehealthKeywords())
                    .containsExactly("Telehealth", "Video", "Virtual", "Telemedicine");
        });
    }

    @Test
    void bindsCustomOverridesAndNormalizesNonPositiveValues() {
        contextRunner
                .withPropertyValues(
                        "spine.outpatient.pt.lookback-days=90",
                        "spine.outpatient.pt.completed-page-size=10",
                        "spine.outpatient.pt.scheduling-phone=215-555-0199",
                        "spine.outpatient.pt.scheduling-phone-href=2155550199",
                        "spine.outpatient.pt.classification.location-ids=loc-pt-1, loc-pt-2",
                        "spine.outpatient.pt.classification.exclusions=Occupational Therapy,OT,Physical Medicine,PM&R,Chiropractic")
                .run(context -> {
                    PhysicalTherapyProperties props = context.getBean(PhysicalTherapyProperties.class);
                    assertThat(props.lookbackDays()).isEqualTo(90);
                    assertThat(props.completedPageSize()).isEqualTo(10);
                    assertThat(props.schedulingPhone()).isEqualTo("215-555-0199");
                    assertThat(props.schedulingPhoneHref()).isEqualTo("2155550199");
                    assertThat(props.classification().locationIds()).containsExactly("loc-pt-1", "loc-pt-2");
                    assertThat(props.classification().exclusions()).contains("PM&R", "Chiropractic");
                });

        PhysicalTherapyProperties normalized = new PhysicalTherapyProperties(
                0,
                -3,
                "   ",
                "",
                new PhysicalTherapyProperties.Classification(
                        List.of("  PT  ", " "),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of("OT", "PM&R"),
                        List.of()));
        assertThat(normalized.lookbackDays()).isEqualTo(180);
        assertThat(normalized.completedPageSize()).isEqualTo(5);
        assertThat(normalized.schedulingPhone()).isEqualTo("1-800-JEFF-NOW");
        assertThat(normalized.schedulingPhoneHref()).isEqualTo("18005333669");
        assertThat(normalized.classification().departmentNames()).containsExactly("PT");
        assertThat(normalized.classification().exclusions()).containsExactly("OT", "PM&R");
    }

    @Configuration
    @EnableConfigurationProperties(PhysicalTherapyProperties.class)
    static class TestConfig {}
}
