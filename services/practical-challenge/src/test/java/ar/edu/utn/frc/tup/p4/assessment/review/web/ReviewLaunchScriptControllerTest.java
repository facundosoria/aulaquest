package ar.edu.utn.frc.tup.p4.assessment.review.web;

import ar.edu.utn.frc.tup.p4.assessment.review.application.ReviewSessionService;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopAppProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopRequirementsProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.LaunchScriptRateLimiter;
import ar.edu.utn.frc.tup.p4.assessment.session.web.ClientIpResolver;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The public review launcher asks for the code, so the URL that reaches it never carries one. */
class ReviewLaunchScriptControllerTest {

    private static final String BASE = "/api/practical-challenge/public/review/launch";
    private static final String IMAGE = "ghcr.io/example/desktop@sha256:"
            + "7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";

    private ReviewSessionService sessions;
    private DesktopAppProperties desktop;
    private LaunchScriptRateLimiter rateLimiter;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        sessions = mock(ReviewSessionService.class);
        desktop = mock(DesktopAppProperties.class);
        rateLimiter = mock(LaunchScriptRateLimiter.class);
        ClientIpResolver clientIps = mock(ClientIpResolver.class);
        when(clientIps.resolve(any())).thenReturn("127.0.0.1");
        mvc = MockMvcBuilders.standaloneSetup(
                        new ReviewLaunchScriptController(sessions, desktop, rateLimiter, clientIps,
                                new DesktopRequirementsProperties(8, 4, 2, 16, 15, 4, "24.0", 19044)))
                .addPlaceholderValue("app.api.public-path", "/api/practical-challenge/public")
                .build();
    }

    @Test
    void servesTheReviewLauncherWithoutLookingAtAnyCode() throws Exception {
        when(desktop.configuredImageRef()).thenReturn(Optional.of(IMAGE));

        mvc.perform(get(BASE + "/run.ps1"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/plain;charset=UTF-8"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "Read-Host 'Review code (XXXX-XXXX)'")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "Read-Host 'Review ticket'")))
                // Always ask: a second run in the same shell must not reuse consumed values.
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("if (-not $env:TPI_REVIEW_CODE)"))));

        mvc.perform(get(BASE + "/run.sh"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Review ticket: ")))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("if [ -z \"${TPI_REVIEW_CODE"))));
    }

    @Test
    void aRateLimitedSourceAnswersTooManyRequests() throws Exception {
        doThrow(new SourceRateLimitedException(30))
                .when(rateLimiter).acquire("127.0.0.1");

        mvc.perform(get(BASE + "/run.sh"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "30"));
    }

    @Test
    void aMissingImageAnswersWithTheImageMessage() throws Exception {
        when(desktop.configuredImageRef()).thenReturn(Optional.empty());

        mvc.perform(get(BASE + "/run.sh"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "APP-E13")));
    }
}
