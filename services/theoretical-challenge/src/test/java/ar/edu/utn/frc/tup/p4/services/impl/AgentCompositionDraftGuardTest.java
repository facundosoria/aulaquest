package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeOwnerRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.security.AgentContext;
import ar.edu.utn.frc.tup.p4.services.ChallengeOriginPort;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import ar.edu.utn.frc.tup.p4.services.G02Port;
import ar.edu.utn.frc.tup.p4.support.ComposedCopies;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * For an agent request every composition (the first and the following ones) asks the Engine whether the challenge
 * is still a DRAFT, and a challenge that is not, or an Engine that does not answer, leaves nothing behind. Human
 * requests never ask.
 */
@SpringBootTest
class AgentCompositionDraftGuardTest {

    private static final String TEACHER = "60000000-0000-4000-8000-000000000004";
    private static final String OTHER_TEACHER = "60000000-0000-4000-8000-000000000005";
    private static final UUID COHORT = UUID.fromString("70000000-0000-4000-8000-000000000001");

    @Autowired
    private ContentComposer composer;
    @Autowired
    private ItemRepository itemRepository;
    @Autowired
    private ContentRepository contentRepository;
    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private ChallengeOriginPort origin;
    @MockitoBean
    private G02Port courses;

    private final UUID challenge = UUID.randomUUID();
    private long itemId;
    private long versionId;
    private Long otherItemId;

    @BeforeEach
    void aQuestionInTheBank() {
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, now);
        item.addVersion("Que es un puerto", ItemType.MULTIPLE_CHOICE, "{\"options\":[\"a\",\"b\"]}",
                "{\"correct_index\":0}", now);
        final ItemEntity saved = itemRepository.saveAndFlush(item);
        itemId = saved.getId();
        versionId = saved.getLatestVersion().getId();
        when(origin.confirmFirstClaim(TestOrganizations.PRIMARY, challenge, TEACHER, null)).thenReturn(COHORT);
        when(courses.membershipOf(TestOrganizations.PRIMARY, COHORT, UUID.fromString(TEACHER)))
                .thenReturn(Optional.of(new CohortMembership(COHORT, CohortRole.PROFESSOR, true, true)));
    }

    @AfterEach
    void cleanUp() {
        AgentContext.clear();
        jdbc.update("DELETE FROM teoricos.outbox_event WHERE kafka_key = ?", challenge.toString());
        jdbc.update("DELETE FROM teoricos.challenge_history WHERE challenge_id = ?", challenge);
        jdbc.update("DELETE FROM teoricos.content_items WHERE content_id IN "
                + "(SELECT id FROM teoricos.contents WHERE challenge_id = ?)", challenge);
        jdbc.update("DELETE FROM teoricos.contents WHERE challenge_id = ?", challenge);
        jdbc.update("DELETE FROM teoricos.challenge_owner WHERE challenge_id = ?", challenge);
        deleteItem(itemId);
        if (otherItemId != null) {
            deleteItem(otherItemId);
        }
    }

    private void deleteItem(final long id) {
        ComposedCopies.deleteCopiesOf(jdbc, id);
        jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id = ?", id);
        jdbc.update("DELETE FROM teoricos.items WHERE id = ?", id);
    }

    private long owners() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.challenge_owner WHERE challenge_id = ?", Long.class,
                challenge);
    }

    private long contents() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.contents WHERE challenge_id = ?", Long.class,
                challenge);
    }

    @Test
    @DisplayName("An agent asks the Engine on the first composition and on every later one")
    void everyAgentCompositionChecksTheDraftState() {
        AgentContext.set("claude-code");

        composer.compose(TestOrganizations.PRIMARY, TEACHER, request());
        composer.compose(TestOrganizations.PRIMARY, TEACHER, request());

        verify(origin, times(2)).requireDraft(TestOrganizations.PRIMARY, challenge);
        assertEquals(2, contents());
    }

    @Test
    @DisplayName("When the challenge was published after the first composition, the next agent one is a 409")
    void aPublishedChallengeRejectsTheRecomposition() {
        AgentContext.set("claude-code");
        composer.compose(TestOrganizations.PRIMARY, TEACHER, request());
        doThrow(new TheoryException(TheoryErrorCode.CONFLICT, "challenge_id: agent.challenge_not_draft"))
                .when(origin).requireDraft(TestOrganizations.PRIMARY, challenge);

        final ResponseStatusException rejected = assertThrows(ResponseStatusException.class,
                () -> composer.compose(TestOrganizations.PRIMARY, TEACHER, request()));

        assertEquals(HttpStatus.CONFLICT, rejected.getStatusCode());
        assertEquals(1, contents());
    }

    @Test
    @DisplayName("An Engine that does not answer fails the agent composition closed with 503 and saves nothing")
    void anUnreachableEngineLeavesNothing() {
        AgentContext.set("claude-code");
        doThrow(new TheoryException(TheoryErrorCode.SERVICE_UNAVAILABLE, "engine down"))
                .when(origin).requireDraft(TestOrganizations.PRIMARY, challenge);

        final ResponseStatusException rejected = assertThrows(ResponseStatusException.class,
                () -> composer.compose(TestOrganizations.PRIMARY, TEACHER, request()));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, rejected.getStatusCode());
        assertEquals(0, contents());
        assertFalse(contentRepository.findFirstByChallengeIdOrderByCreatedAtDesc(challenge).isPresent());
    }

    @Test
    @DisplayName("A human composition never asks the Engine for the state")
    void humanRequestsAreUnchanged() {
        composer.compose(TestOrganizations.PRIMARY, TEACHER, request());
        composer.compose(TestOrganizations.PRIMARY, TEACHER, request());

        verify(origin, never()).requireDraft(any(), any());
        assertEquals(2, contents());
    }

    @Test
    @DisplayName("F1: a non-draft challenge of another professor answers 404 like an unknown one, never 409")
    void anotherProfessorsNonDraftChallengeIsNotRevealed() {
        AgentContext.set("claude-code");
        doThrow(notFound()).when(origin).confirmFirstClaim(TestOrganizations.PRIMARY, challenge, TEACHER, null);
        doThrow(notDraft()).when(origin).requireDraft(TestOrganizations.PRIMARY, challenge);

        final ResponseStatusException rejected = assertThrows(ResponseStatusException.class,
                () -> composer.compose(TestOrganizations.PRIMARY, TEACHER, request()));

        final ResponseStatusException unknown = notFound();
        assertEquals(unknown.getStatusCode(), rejected.getStatusCode());
        assertEquals(unknown.getReason(), rejected.getReason());
        verify(origin, never()).requireDraft(any(), any());
        assertEquals(0, contents());
        assertEquals(0, owners());
    }

    @Test
    @DisplayName("F1: a non-draft challenge already claimed by another professor answers 404, never 409")
    void aClaimedChallengeOfAnotherProfessorIsNotRevealed() {
        when(origin.confirmFirstClaim(TestOrganizations.PRIMARY, challenge, TEACHER, null)).thenReturn(null);
        composer.compose(TestOrganizations.PRIMARY, TEACHER, request());
        final long otherVersion = otherTeachersQuestion();
        AgentContext.set("claude-code");
        doThrow(notDraft()).when(origin).requireDraft(TestOrganizations.PRIMARY, challenge);

        final ResponseStatusException rejected = assertThrows(ResponseStatusException.class,
                () -> composer.compose(TestOrganizations.PRIMARY, OTHER_TEACHER, request(otherVersion)));

        assertEquals(HttpStatus.NOT_FOUND, rejected.getStatusCode());
        verify(origin, never()).requireDraft(any(), any());
        assertEquals(1, contents());
    }

    @Test
    @DisplayName("F1: the owner's agent still gets 409 on a non-draft challenge, and the claim is rolled back")
    void theOwnersNonDraftChallengeIsStillA409() {
        AgentContext.set("claude-code");
        doThrow(notDraft()).when(origin).requireDraft(TestOrganizations.PRIMARY, challenge);

        final ResponseStatusException rejected = assertThrows(ResponseStatusException.class,
                () -> composer.compose(TestOrganizations.PRIMARY, TEACHER, request()));

        assertEquals(HttpStatus.CONFLICT, rejected.getStatusCode());
        assertEquals(0, contents());
        assertEquals(0, owners());
    }

    private TheoryException notFound() {
        // Same exception the Engine client raises for an unknown challenge and for another author's one.
        return new TheoryException(TheoryErrorCode.NOT_FOUND, "no existe el desafio " + challenge);
    }

    private static TheoryException notDraft() {
        return new TheoryException(TheoryErrorCode.CONFLICT, "challenge_id: agent.challenge_not_draft");
    }

    private long otherTeachersQuestion() {
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, OTHER_TEACHER, now);
        item.addVersion("Que es un socket", ItemType.MULTIPLE_CHOICE, "{\"options\":[\"a\",\"b\"]}",
                "{\"correct_index\":0}", now);
        final ItemEntity saved = itemRepository.saveAndFlush(item);
        otherItemId = saved.getId();
        return saved.getLatestVersion().getId();
    }

    private ComposeContentRequest request() {
        return request(versionId);
    }

    private ComposeContentRequest request(final long version) {
        return new ComposeContentRequest(challenge, List.of(new ContentItemRequest(version, 1,
                new BigDecimal("100.00"))), null, null, null, null, null, null, null, null, null);
    }
}
