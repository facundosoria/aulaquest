package ar.edu.utn.frc.tup.p4.assessment.review.web;

import ar.edu.utn.frc.tup.p4.assessment.review.application.ReviewAuthoringService;
import ar.edu.utn.frc.tup.p4.assessment.review.application.ReviewSessionService;
import ar.edu.utn.frc.tup.p4.assessment.review.application.ReviewTokenService;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewSessionConflictException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewTokenInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.ReviewArchiveEntity;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.ReviewSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.ReviewSessionStore;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewAuthoringStateResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewCommentResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewExchangeResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewSessionStatusResponse;
import ar.edu.utn.frc.tup.p4.assessment.session.web.ClientIpResolver;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.Mockito.verify;

/** Wire contract of the public reviewer routes: exchange, archive and authoring. */
class PublicReviewControllerTest {

    private static final String ATTEMPT = "attempt-1";
    private static final UUID REVIEW = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String BASE = "/api/practical-challenge/public/review";
    private static final String TOKEN = "Bearer review-token";

    private ReviewSessionService sessions;
    private ReviewTokenService tokens;
    private ReviewSessionStore store;
    private ReviewAuthoringService authoring;
    private MockMvc mvc;
    private ReviewSessionEntity session;

    @BeforeEach
    void setUp() {
        sessions = mock(ReviewSessionService.class);
        tokens = mock(ReviewTokenService.class);
        store = mock(ReviewSessionStore.class);
        authoring = mock(ReviewAuthoringService.class);
        ClientIpResolver clientIps = mock(ClientIpResolver.class);
        when(clientIps.resolve(any())).thenReturn("127.0.0.1");
        session = ReviewSessionEntity.builder().id(REVIEW).attemptId(ATTEMPT).teacherId("professor-1").build();
        mvc = MockMvcBuilders.standaloneSetup(
                        new PublicReviewController(sessions, tokens, store, authoring, clientIps))
                .addPlaceholderValue("app.api.public-path", "/api/practical-challenge/public")
                .setControllerAdvice(new ReviewExceptionHandler())
                .build();
    }

    @Test
    void exchangesTheCodeWithTheContractHeader() throws Exception {
        when(sessions.exchange("1.1", "127.0.0.1", "ABCD-EFGH", "ticket")).thenReturn(new ReviewExchangeResponse(
                "review-token", Instant.parse("2026-10-21T13:00:00Z"),
                new ReviewExchangeResponse.ReviewPackagePayload(ATTEMPT, "a".repeat(40),
                        Map.of("toolchains", List.of()),
                        new ReviewExchangeResponse.ReviewArchivePayload("/archive", "f".repeat(64), 3))));

        mvc.perform(post(BASE + "/sessions/ABCD-EFGH/exchange")
                        .header("X-Assessment-Contract", "1.1")
                        .header("X-Review-Ticket", "ticket")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.review_token").value("review-token"))
                .andExpect(jsonPath("$.review_package.attempt_id").value(ATTEMPT))
                .andExpect(jsonPath("$.review_package.archive.sha256").value("f".repeat(64)));
    }

    @Test
    void servesTheArchiveWithTheTokenAndNoStore() throws Exception {
        when(tokens.authenticateForSession(TOKEN, REVIEW)).thenReturn(session);
        when(store.archiveOf(REVIEW)).thenReturn(Optional.of(ReviewArchiveEntity.builder()
                .reviewId(REVIEW).archive(new byte[] {1, 2, 3}).sha256("f".repeat(64)).byteLength(3).build()));

        mvc.perform(get(BASE + "/sessions/" + REVIEW + "/archive").header("Authorization", TOKEN))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/zip"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().bytes(new byte[] {1, 2, 3}));
    }

    @Test
    void refusesAnArchiveWithoutAValidToken() throws Exception {
        when(tokens.authenticateForSession(null, REVIEW)).thenThrow(new ReviewTokenInvalidException());

        mvc.perform(get(BASE + "/sessions/" + REVIEW + "/archive"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").exists());
    }

    @Test
    void answersNotFoundWhenTheSessionHasNoArchive() throws Exception {
        when(tokens.authenticateForSession(TOKEN, REVIEW)).thenReturn(session);
        when(store.archiveOf(REVIEW)).thenReturn(Optional.empty());

        mvc.perform(get(BASE + "/sessions/" + REVIEW + "/archive").header("Authorization", TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(org.hamcrest.Matchers.endsWith("review-archive-not-found")));
    }

    @Test
    void servesTheLifecycleOfTheReviewToken() throws Exception {
        Instant expiresAt = Instant.parse("2026-10-21T15:00:00Z");
        when(tokens.authenticateForAttempt(TOKEN, ATTEMPT)).thenReturn(session);
        when(sessions.status(session)).thenReturn(new ReviewSessionStatusResponse(true, expiresAt,
                Instant.parse("2026-10-21T14:45:00Z"), false, Instant.parse("2026-10-21T17:00:00Z")));

        mvc.perform(get(BASE + "/attempts/" + ATTEMPT + "/review/session").header("Authorization", TOKEN))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.expires_at").value("2026-10-21T15:00:00Z"))
                .andExpect(jsonPath("$.extendable_at").value("2026-10-21T14:45:00Z"))
                .andExpect(jsonPath("$.can_extend").value(false))
                .andExpect(jsonPath("$.max_expires_at").value("2026-10-21T17:00:00Z"));
    }

    @Test
    void extendsTheReviewTokenDuringItsLastMinutes() throws Exception {
        Instant extended = Instant.parse("2026-10-21T16:00:00Z");
        when(tokens.authenticateForAttempt(TOKEN, ATTEMPT)).thenReturn(session);
        when(sessions.extend(session)).thenReturn(new ReviewSessionStatusResponse(true, extended,
                Instant.parse("2026-10-21T15:45:00Z"), false, Instant.parse("2026-10-21T17:00:00Z")));

        mvc.perform(post(BASE + "/attempts/" + ATTEMPT + "/review/session/extend").header("Authorization", TOKEN))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.expires_at").value("2026-10-21T16:00:00Z"));
    }

    @Test
    void answersConflictWhenTheTokenCannotBeExtendedYet() throws Exception {
        when(tokens.authenticateForAttempt(TOKEN, ATTEMPT)).thenReturn(session);
        when(sessions.extend(session)).thenThrow(new ReviewSessionConflictException("too early"));

        mvc.perform(post(BASE + "/attempts/" + ATTEMPT + "/review/session/extend").header("Authorization", TOKEN))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(org.hamcrest.Matchers.endsWith("review-session-conflict")));
    }

    @Test
    void revokesTheTokenWithoutTouchingTheDraft() throws Exception {
        when(tokens.authenticateForAttempt(TOKEN, ATTEMPT)).thenReturn(session);

        mvc.perform(delete(BASE + "/attempts/" + ATTEMPT + "/review/session").header("Authorization", TOKEN))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Cache-Control", "no-store"));

        verify(sessions).revoke(session);
    }

    @Test
    void refusesTheSessionRoutesWithoutAValidToken() throws Exception {
        when(tokens.authenticateForAttempt(null, ATTEMPT)).thenThrow(new ReviewTokenInvalidException());

        mvc.perform(get(BASE + "/attempts/" + ATTEMPT + "/review/session"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void readsTheAuthoringState() throws Exception {
        when(tokens.authenticateForAttempt(TOKEN, ATTEMPT)).thenReturn(session);
        when(authoring.state(session)).thenReturn(new ReviewAuthoringStateResponse(List.of(), "", false, null,
                List.of(), null, true));

        mvc.perform(get(BASE + "/attempts/" + ATTEMPT + "/review").header("Authorization", TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.published").value(false))
                .andExpect(jsonPath("$.tests").isEmpty())
                .andExpect(jsonPath("$.template_diff_truncated").value(true));
    }

    @Test
    void savesTheDraftSummaryWithoutPublishing() throws Exception {
        when(tokens.authenticateForAttempt(TOKEN, ATTEMPT)).thenReturn(session);
        when(authoring.saveDraft(session, "Done")).thenReturn(
                new ReviewAuthoringStateResponse(List.of(), "Done", false, null, List.of(), null, false));

        mvc.perform(post(BASE + "/attempts/" + ATTEMPT + "/review/draft")
                        .header("Authorization", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"summary\":\"Done\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary").value("Done"))
                .andExpect(jsonPath("$.published").value(false));
    }

    @Test
    void addsACommentToTheDraft() throws Exception {
        when(tokens.authenticateForAttempt(TOKEN, ATTEMPT)).thenReturn(session);
        when(authoring.addComment(eq(session), any())).thenReturn(new ReviewCommentResponse(
                UUID.fromString("22222222-2222-2222-2222-222222222222"), "src/Main.java", 1, 2, "Rename",
                "int total = 0;"));

        mvc.perform(post(BASE + "/attempts/" + ATTEMPT + "/review/comments")
                        .header("Authorization", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"path":"src/Main.java","start_line":1,"end_line":2,"body":"Rename",
                                 "suggestion":"int total = 0;"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.comment_id").value("22222222-2222-2222-2222-222222222222"))
                .andExpect(jsonPath("$.start_line").value(1));
    }
}
