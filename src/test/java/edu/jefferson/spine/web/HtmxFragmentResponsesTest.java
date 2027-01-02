package edu.jefferson.spine.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.ui.ConcurrentModel;
import org.springframework.ui.Model;

/**
 * Unit tests for {@link HtmxFragmentResponses} verifying {@code 422} retarget headers, {@code 303}
 * redirects vs. HTMX fragments, and post-commit FHIR outage responses.
 */
class HtmxFragmentResponsesTest {

    @Test
    void sets422RetargetAndOuterHtmlHeaders() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        String view = HtmxFragmentResponses.unprocessableRetarget(
                "#new-pain-procedure-form", "patient/painManagement/procedureForm", response);

        assertThat(view).isEqualTo("patient/painManagement/procedureForm");
        assertThat(response.getStatus()).isEqualTo(422);
        assertThat(response.getHeader("HX-Retarget")).isEqualTo("#new-pain-procedure-form");
        assertThat(response.getHeader("HX-Reswap")).isEqualTo("outerHTML");
    }

    @Test
    void handlesSeeOtherRedirectVsHtmxFragmentAndPostCommitOutage() {
        MockHttpServletResponse redirectResponse = new MockHttpServletResponse();
        assertThat(HtmxFragmentResponses.seeOtherOrFragment(
                        false, "/patient/pain-management", "patient/painManagement/visits", redirectResponse))
                .isNull();
        assertThat(redirectResponse.getStatus()).isEqualTo(303);
        assertThat(redirectResponse.getHeader("Location")).isEqualTo("/patient/pain-management");

        MockHttpServletResponse htmxResponse = new MockHttpServletResponse();
        assertThat(HtmxFragmentResponses.seeOtherOrFragment(
                        true, "/patient/pain-management", "patient/painManagement/visits", htmxResponse))
                .isEqualTo("patient/painManagement/visits");
        assertThat(htmxResponse.getStatus()).isEqualTo(200);

        MockHttpServletResponse outageRedirect = new MockHttpServletResponse();
        Model redirectModel = new ConcurrentModel();
        assertThat(HtmxFragmentResponses.postCommitOutage(
                        false,
                        "/patient/pain-management",
                        "patient.pain.toast.created",
                        "patient/painManagement/visits",
                        outageRedirect,
                        redirectModel))
                .isNull();
        assertThat(outageRedirect.getStatus()).isEqualTo(303);
        assertThat(outageRedirect.getHeader("Location")).isEqualTo("/patient/pain-management");
        assertThat(redirectModel.asMap()).isEmpty();

        MockHttpServletResponse outageHtmx = new MockHttpServletResponse();
        Model htmxModel = new ConcurrentModel();
        assertThat(HtmxFragmentResponses.postCommitOutage(
                        true,
                        "/patient/pain-management",
                        "patient.pain.toast.created",
                        "patient/painManagement/visits",
                        outageHtmx,
                        htmxModel))
                .isEqualTo("patient/painManagement/visits");
        assertThat(htmxModel.getAttribute("loadError")).isEqualTo(true);
        assertThat(htmxModel.getAttribute("toastMessageKey")).isEqualTo("patient.pain.toast.created");
    }
}
