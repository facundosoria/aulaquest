package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.administration.exceptions.GitInstallationVerificationException;
import ar.edu.utn.frc.tup.p4.administration.services.GitIntegrationService;
import ar.edu.utn.frc.tup.p4.administration.services.impl.GitInstallationFlowService;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessConflictException;
import ar.edu.utn.frc.tup.p4.configs.GitIntegrationProperties;
import ar.edu.utn.frc.tup.p4.controllers.GlobalExceptionHandler;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Clock;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP mapping of the public GitHub callback: the browser gets a redirect only to
 * the persisted organization route under the configured frontend origin, and no
 * sensitive value comes back in the URL.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for GitIntegrationCallbackController")
class GitIntegrationCallbackControllerTest {

    /** Callback path. */
    private static final String CALLBACK = "/api/backoffice/public/git-integrations/github/callback";

    /** Configured frontend origin. */
    private static final String FRONTEND_ORIGIN = "https://backoffice.example";

    /** Return path persisted with the flow. */
    private static final String RETURN_PATH = "/o/tup/admin/settings";

    /** A second route that a session of another organization must never select. */
    private static final String OTHER_RETURN_PATH = "/o/other/admin/settings";

    /** Origins without a path, query or fragment. */
    private static final String FRONTEND_ORIGIN_WITH_PATH = "https://backoffice.example/admin";

    /** Course callback that receives the states owned by the other service. */
    private static final String COURSE_CALLBACK_URL = "https://course.example/api/course/public"
            + "/course-cohorts/git/installations/github/callback";

    /** Plain state of the tests; it must never appear in a response. */
    private static final String STATE = "plain-state-value";

    /** Installation id of the tests; it must never appear in a response. */
    private static final String INSTALLATION_ID = "12345678";

    /** Setup action reported by GitHub. */
    private static final String SETUP_ACTION = "install";

    /** Organization of the browser session that must not replace the persisted route. */
    private static final String ORGANIZATION_B = UUID.fromString("22222222-2222-4222-8222-222222222222").toString();

    /** Mocked use case port. */
    @Mock
    private GitIntegrationService service;

    /** Mocked owner of the installation state. */
    @Mock
    private GitInstallationFlowService flowService;

    /** Settings of the test. */
    private GitIntegrationProperties properties;

    /** MockMvc over the controller alone. */
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        properties = new GitIntegrationProperties();
        properties.setFrontendReturnUrl(FRONTEND_ORIGIN);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new GitIntegrationCallbackController(service, flowService, properties))
                .setControllerAdvice(new GlobalExceptionHandler(), new GitInstallationVerificationExceptionHandler(Clock.systemUTC()))
                .addPlaceholderValue("app.api.public-path", "/api/backoffice/public")
                .build();
    }

    private void ownState(String returnPath) {
        when(flowService.belongsToThisService(STATE)).thenReturn(true);
        when(flowService.returnPathFor(STATE)).thenReturn(returnPath);
        when(flowService.isValidReturnPath(returnPath)).thenReturn(RETURN_PATH.equals(returnPath));
    }

    private void assertRedirectsTo(String result, String path, String code) {
        String location = result;
        assertEquals(FRONTEND_ORIGIN + path + "?result=" + code, location);
        assertFalse(location.contains(STATE), "The state must not travel back");
        assertFalse(location.contains(INSTALLATION_ID), "The installation id must not travel back");
    }

    private void assertRedirectsToCourse(MvcResult result, String query) {
        String location = result.getResponse().getHeader("Location");
        assertEquals(HttpStatus.FOUND.value(), result.getResponse().getStatus());
        assertEquals(COURSE_CALLBACK_URL + query, location);
        assertFalse(location.startsWith(FRONTEND_ORIGIN), "The course state must not fall back to the frontend");
    }

    @Test
    @DisplayName("A valid callback redirects to the persisted organization route under the configured origin")
    void callback_valid_redirectsToPersistedRoute() throws Exception {
        // GIVEN
        ownState(RETURN_PATH);

        // WHEN
        MvcResult result = mockMvc.perform(get(CALLBACK).param("installation_id", INSTALLATION_ID)
                        .param("setup_action", "install").param("state", STATE))
                .andExpect(status().isFound())
                .andReturn();

        // THEN
        assertRedirectsTo(result.getResponse().getHeader("Location"), RETURN_PATH, "installation_completed");
        verify(service).completeInstallation(INSTALLATION_ID, STATE);
    }

    @Test
    @DisplayName("A session of another organization cannot replace the org route persisted with the state")
    void callback_otherSessionOrganization_usesPersistedRoute() throws Exception {
        // GIVEN
        ownState(RETURN_PATH);

        // WHEN
        MvcResult result = mockMvc.perform(get(CALLBACK).param("installation_id", INSTALLATION_ID)
                        .param("state", STATE)
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "other-admin")
                        .header("X-User-Roles", "ADMIN")
                        .header("X-Organization-Id", ORGANIZATION_B))
                .andExpect(status().isFound())
                .andReturn();

        // THEN
        assertRedirectsTo(result.getResponse().getHeader("Location"), RETURN_PATH, "installation_completed");
        assertFalse(result.getResponse().getHeader("Location").contains(OTHER_RETURN_PATH));
    }

    @Test
    @DisplayName("A flow without a persisted route answers without redirect instead of inventing a frontend path")
    void callback_withoutReturnPath_doesNotRedirect() throws Exception {
        // GIVEN
        ownState(null);

        // WHEN / THEN
        mockMvc.perform(get(CALLBACK).param("installation_id", INSTALLATION_ID).param("state", STATE))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Location"));
        verify(service).completeInstallation(INSTALLATION_ID, STATE);
    }

    @Test
    @DisplayName("A persisted path outside the allowlist is never used for the redirect")
    void callback_persistedInvalidPath_doesNotRedirect() throws Exception {
        // GIVEN
        ownState("https://evil.example/o/tup/admin/settings");

        // WHEN / THEN
        mockMvc.perform(get(CALLBACK).param("installation_id", INSTALLATION_ID).param("state", STATE))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Location"));
    }

    @Test
    @DisplayName("A configured return URL with a path is not a bare origin and is never used")
    void callback_originWithPath_doesNotRedirect() throws Exception {
        // GIVEN
        properties.setFrontendReturnUrl(FRONTEND_ORIGIN_WITH_PATH);
        ownState(RETURN_PATH);

        // WHEN / THEN
        mockMvc.perform(get(CALLBACK).param("installation_id", INSTALLATION_ID).param("state", STATE))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Location"));
    }

    @Test
    @DisplayName("A foreign state with a course callback is forwarded and the return path is untouched")
    void callback_foreignState_redirectsToCourse() throws Exception {
        // GIVEN
        when(flowService.belongsToThisService(STATE)).thenReturn(false);
        properties.setCourseCallbackUrl(COURSE_CALLBACK_URL);

        // WHEN
        MvcResult result = mockMvc.perform(get(CALLBACK).param("installation_id", INSTALLATION_ID)
                        .param("setup_action", SETUP_ACTION).param("state", STATE))
                .andExpect(status().isFound())
                .andReturn();

        // THEN
        assertRedirectsToCourse(result, "?state=" + STATE + "&installation_id=" + INSTALLATION_ID
                + "&setup_action=" + SETUP_ACTION);
        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("A foreign cancellation without installation_id is forwarded without inventing parameters")
    void callback_foreignCancellation_redirectsToCourseWithoutInstallationId() throws Exception {
        // GIVEN
        when(flowService.belongsToThisService(STATE)).thenReturn(false);
        properties.setCourseCallbackUrl(COURSE_CALLBACK_URL);

        // WHEN
        MvcResult result = mockMvc.perform(get(CALLBACK).param("state", STATE))
                .andExpect(status().isFound())
                .andReturn();

        // THEN
        String location = result.getResponse().getHeader("Location");
        assertRedirectsToCourse(result, "?state=" + STATE);
        assertFalse(location.contains("installation_id"), "A cancellation must not invent an installation id");
        assertFalse(location.contains("setup_action"), "A cancellation must not invent a setup action");
        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("A foreign state without a course callback keeps the legacy non-redirect behavior")
    void callback_foreignStateWithoutCourseUrl_keepsLegacyBehavior() throws Exception {
        // GIVEN
        when(flowService.belongsToThisService(STATE)).thenReturn(false);
        properties.setCourseCallbackUrl("");
        doThrow(new BusinessConflictException("invalid state"))
                .when(service).completeInstallation(INSTALLATION_ID, STATE);

        // WHEN / THEN
        mockMvc.perform(get(CALLBACK).param("installation_id", INSTALLATION_ID).param("state", STATE))
                .andExpect(status().isConflict());
        verify(service).completeInstallation(INSTALLATION_ID, STATE);
    }

    @Test
    @DisplayName("An invalid state without a persisted route answers 409 without redirect")
    void callback_invalidState_returns409() throws Exception {
        // GIVEN
        ownState(null);
        doThrow(new BusinessConflictException("invalid state"))
                .when(service).completeInstallation(INSTALLATION_ID, STATE);

        // WHEN / THEN
        mockMvc.perform(get(CALLBACK).param("installation_id", INSTALLATION_ID).param("state", STATE))
                .andExpect(status().isConflict())
                .andExpect(header().doesNotExist("Location"));
    }

    @Test
    @DisplayName("A storage failure without a route answers 500 and never exposes the state in logs")
    void callback_storageFailure_noRedirectWithoutState() throws Exception {
        // GIVEN
        ownState(null);
        doThrow(new DataIntegrityViolationException("could not execute statement; state=" + STATE))
                .when(service).completeInstallation(INSTALLATION_ID, STATE);
        Logger controllerLogger = (Logger) LoggerFactory.getLogger(GitIntegrationCallbackController.class);
        Level previousLevel = controllerLogger.getLevel();
        controllerLogger.setLevel(Level.ALL);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        controllerLogger.addAppender(logs);

        try {
            // WHEN / THEN
            mockMvc.perform(get(CALLBACK).param("installation_id", INSTALLATION_ID).param("state", STATE))
                    .andExpect(status().isInternalServerError())
                    .andExpect(header().doesNotExist("Location"));
            for (ILoggingEvent event : logs.list) {
                assertFalse(event.getFormattedMessage().contains(STATE), "The state must never be logged");
            }
        } finally {
            controllerLogger.detachAppender(logs);
            controllerLogger.setLevel(previousLevel);
        }
    }

    @Test
    @DisplayName("GitHub coming back without an installation redirects to the persisted route as cancelled")
    void callback_withoutInstallationId_redirectsCancelled() throws Exception {
        // GIVEN
        ownState(RETURN_PATH);

        // WHEN
        MvcResult result = mockMvc.perform(get(CALLBACK).param("state", STATE))
                .andExpect(status().isFound())
                .andReturn();

        // THEN
        assertRedirectsTo(result.getResponse().getHeader("Location"), RETURN_PATH, "installation_cancelled");
        verify(service).cancelInstallation(STATE);
    }

    @Test
    @DisplayName("A cancellation with invalid state answers 409")
    void callback_withoutInstallationIdInvalidState_returns409() throws Exception {
        // GIVEN
        ownState(null);
        doThrow(new BusinessConflictException("invalid state")).when(service).cancelInstallation(STATE);

        // WHEN / THEN
        mockMvc.perform(get(CALLBACK).param("state", STATE))
                .andExpect(status().isConflict())
                .andExpect(header().doesNotExist("Location"));
        verify(service).cancelInstallation(STATE);
    }

    @Test
    @DisplayName("A callback without state is malformed and answers 400")
    void callback_withoutState_returns400() throws Exception {
        // WHEN / THEN
        mockMvc.perform(get(CALLBACK).param("installation_id", INSTALLATION_ID))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("A non-numeric installation_id answers 400 with the stable code")
    void callback_nonNumericInstallationId_returns400() throws Exception {
        // GIVEN
        ownState(null);
        doThrow(new GitInstallationVerificationException(HttpStatus.BAD_REQUEST, "installation_id_invalid",
                "installation_id must be a positive number", false))
                .when(service).completeInstallation("abc", STATE);

        // WHEN / THEN
        mockMvc.perform(get(CALLBACK).param("installation_id", "abc").param("state", STATE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("installation_id_invalid"));
    }

    @Test
    @DisplayName("A verification failure answers 422 without redirect")
    void callback_verificationFailure_returns422() throws Exception {
        // GIVEN
        ownState(null);
        doThrow(new GitInstallationVerificationException(HttpStatus.UNPROCESSABLE_ENTITY,
                "installation_not_found_for_app", "No installation was found.", false))
                .when(service).completeInstallation(INSTALLATION_ID, STATE);

        // WHEN / THEN
        mockMvc.perform(get(CALLBACK).param("installation_id", INSTALLATION_ID).param("state", STATE))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(header().doesNotExist("Location"));
    }

    @Test
    @DisplayName("An invalid state with a persisted route redirects with invalid_or_expired_state")
    void callback_invalidStateWithRoute_redirectsInvalidState() throws Exception {
        // GIVEN
        ownState(RETURN_PATH);
        doThrow(new BusinessConflictException("invalid state"))
                .when(service).completeInstallation(INSTALLATION_ID, STATE);

        // WHEN
        MvcResult result = mockMvc.perform(get(CALLBACK).param("installation_id", INSTALLATION_ID)
                        .param("state", STATE))
                .andExpect(status().isFound())
                .andReturn();

        // THEN
        assertRedirectsTo(result.getResponse().getHeader("Location"), RETURN_PATH, "invalid_or_expired_state");
    }

    @Test
    @DisplayName("A storage failure with a persisted route redirects with installation_failed")
    void callback_storageFailureWithRoute_redirectsFailed() throws Exception {
        // GIVEN
        ownState(RETURN_PATH);
        doThrow(new DataIntegrityViolationException("boom"))
                .when(service).completeInstallation(INSTALLATION_ID, STATE);

        // WHEN
        MvcResult result = mockMvc.perform(get(CALLBACK).param("installation_id", INSTALLATION_ID)
                        .param("state", STATE))
                .andExpect(status().isFound())
                .andReturn();

        // THEN
        assertRedirectsTo(result.getResponse().getHeader("Location"), RETURN_PATH, "installation_failed");
    }

    @Test
    @DisplayName("Without a configured origin a valid callback answers 200")
    void callback_validWithoutOrigin_returns200() throws Exception {
        // GIVEN
        properties.setFrontendReturnUrl("");
        ownState(RETURN_PATH);

        // WHEN / THEN
        mockMvc.perform(get(CALLBACK).param("installation_id", INSTALLATION_ID).param("state", STATE))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Location"));
    }

    @Test
    @DisplayName("Without a configured origin there is no redirect even for an invalid state")
    void callback_invalidStateWithoutOrigin_returns409() throws Exception {
        // GIVEN
        properties.setFrontendReturnUrl(" ");
        ownState(RETURN_PATH);
        doThrow(new BusinessConflictException("invalid state"))
                .when(service).completeInstallation(INSTALLATION_ID, STATE);

        // WHEN / THEN
        mockMvc.perform(get(CALLBACK).param("installation_id", INSTALLATION_ID).param("state", STATE))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Without a configured origin a callback without installation_id cancels and answers 204")
    void callback_withoutInstallationIdAndOrigin_cancelsAndReturns204() throws Exception {
        // GIVEN
        properties.setFrontendReturnUrl("");
        ownState(RETURN_PATH);

        // WHEN
        mockMvc.perform(get(CALLBACK).param("state", STATE))
                .andExpect(status().isNoContent())
                .andExpect(header().doesNotExist("Location"));

        // THEN
        verify(service).cancelInstallation(STATE);
    }
}
