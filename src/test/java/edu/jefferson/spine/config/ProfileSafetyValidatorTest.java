package edu.jefferson.spine.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

/**
 * Unit tests for {@link ProfileSafetyValidator}.
 */
class ProfileSafetyValidatorTest {

    @Test
    void rejectsMockWithoutDev() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("mock");
        assertThatThrownBy(() -> new ProfileSafetyValidator(env).validate())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("mock");

        MockEnvironment prodMock = new MockEnvironment();
        prodMock.setActiveProfiles("prod", "mock");
        assertThatThrownBy(() -> new ProfileSafetyValidator(prodMock).validate())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void allowsValidProfileCombinations() {
        for (String[] profiles : new String[][] {{}, {"prod"}, {"dev", "mock"}, {"dev", "epic"}}) {
            MockEnvironment env = new MockEnvironment();
            env.setActiveProfiles(profiles);
            assertThatCode(() -> new ProfileSafetyValidator(env).validate()).doesNotThrowAnyException();
        }
    }
}
