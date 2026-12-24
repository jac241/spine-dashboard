package edu.jefferson.spine.web;

import static org.assertj.core.api.Assertions.assertThat;

import gg.jte.ContentType;
import gg.jte.TemplateEngine;
import gg.jte.output.StringOutput;
import gg.jte.resolve.DirectoryCodeResolver;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.security.web.csrf.DefaultCsrfToken;
import org.springframework.validation.BeanPropertyBindingResult;

/**
 * Unit tests for JTE web helper classes ({@link SpringLocalizationSupport} and
 * {@link ValidationHelper}).
 */
class WebHelpersTest {

    @Test
    void localizationSupportResolvesKeysAndFallsBackToKey() {
        StaticMessageSource source = new StaticMessageSource();
        source.addMessage("app.name", Locale.ENGLISH, "MyJeffersonHealth");
        SpringLocalizationSupport i18n = new SpringLocalizationSupport(source, Locale.ENGLISH);

        assertThat(i18n.lookup("app.name")).isEqualTo("MyJeffersonHealth");
        assertThat(i18n.lookup("missing.key")).isEqualTo("missing.key");
    }

    @Test
    void validationHelperExposesFieldErrors() {
        assertThat(ValidationHelper.empty().hasErrors()).isFalse();
        assertThat(ValidationHelper.empty().getError("field")).isNull();

        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new DummyForm(), "form");
        binding.rejectValue("name", "required", "Name is required");
        ValidationHelper helper = new ValidationHelper(binding);

        assertThat(helper.hasErrors()).isTrue();
        assertThat(helper.hasError("name")).isTrue();
        assertThat(helper.getError("name")).isEqualTo("Name is required");
        assertThat(helper.getErrors("name")).containsExactly("Name is required");
    }

    @Test
    void csrfHiddenInputTemplateRendersHiddenInput() {
        TemplateEngine engine =
                TemplateEngine.create(new DirectoryCodeResolver(Path.of("src/main/jte")), ContentType.Html);
        StringOutput output = new StringOutput();
        engine.render(
                "components/csrfHiddenInput.jte",
                Map.of("csrf", new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "test-csrf-token")),
                output);

        assertThat(output.toString()).contains("<input type=\"hidden\" name=\"_csrf\" value=\"test-csrf-token\">");
    }

    static final class DummyForm {
        private String name = "";

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }
    }
}
