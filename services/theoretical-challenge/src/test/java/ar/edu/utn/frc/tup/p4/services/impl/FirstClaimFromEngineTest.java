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
import ar.edu.utn.frc.tup.p4.security.OwnershipDeniedException;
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
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * El primer contenido de un desafio toma el curso del Motor, y un rechazo del Motor no deja nada: ni el contenido,
 * ni la fila de {@code challenge_owner}, ni el aviso {@code THEORETICAL_CONTENT_PERSISTED}.
 *
 * <p>Sin {@code @Transactional} en el test: la composicion corre en su propia transaccion, como en produccion,
 * y lo que se revierte se ve en la base.</p>
 */
@SpringBootTest
class FirstClaimFromEngineTest {

    private static final String TEACHER = "60000000-0000-4000-8000-000000000004";
    private static final UUID COHORT = UUID.fromString("70000000-0000-4000-8000-000000000001");

    @Autowired
    private ContentComposer composer;
    @Autowired
    private ItemRepository itemRepository;
    @Autowired
    private ContentRepository contentRepository;
    @Autowired
    private ChallengeOwnerRepository owners;
    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private ChallengeOriginPort origin;
    @MockitoBean
    private G02Port courses;

    private final UUID challenge = UUID.randomUUID();
    private long itemId;
    private long versionId;

    @BeforeEach
    void aQuestionInTheBank() {
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, now);
        item.addVersion("Que es un puerto", ItemType.MULTIPLE_CHOICE, "{\"options\":[\"a\",\"b\"]}",
                "{\"correct_index\":0}", now);
        final ItemEntity saved = itemRepository.saveAndFlush(item);
        itemId = saved.getId();
        versionId = saved.getLatestVersion().getId();
    }

    /** La H2 es compartida entre contextos: se borra solo lo que creo este test. */
    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM teoricos.outbox_event WHERE kafka_key = ?", challenge.toString());
        jdbc.update("DELETE FROM teoricos.challenge_history WHERE challenge_id = ?", challenge);
        jdbc.update("DELETE FROM teoricos.content_items WHERE content_id IN "
                + "(SELECT id FROM teoricos.contents WHERE challenge_id = ?)", challenge);
        jdbc.update("DELETE FROM teoricos.contents WHERE challenge_id = ?", challenge);
        jdbc.update("DELETE FROM teoricos.challenge_owner WHERE challenge_id = ?", challenge);
        ComposedCopies.deleteCopiesOf(jdbc, itemId);
        jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id = ?", itemId);
        jdbc.update("DELETE FROM teoricos.items WHERE id = ?", itemId);
    }

    @Test
    @DisplayName("Un desafio que el Motor no confirma responde 404 y no queda reclamado, guardado ni avisado")
    void anEngineRejectionLeavesNothing() {
        when(origin.confirmFirstClaim(TestOrganizations.PRIMARY, challenge, TEACHER, COHORT))
                .thenThrow(new OwnershipDeniedException(HttpStatus.NOT_FOUND, "no existe el desafio " + challenge));

        final ResponseStatusException rejected = assertThrows(ResponseStatusException.class,
                () -> composer.compose(TestOrganizations.PRIMARY, TEACHER, request(COHORT)));

        assertEquals(HttpStatus.NOT_FOUND, rejected.getStatusCode());
        assertFalse(owners.findById(challenge).isPresent());
        assertFalse(contentRepository.findFirstByChallengeIdOrderByCreatedAtDesc(challenge).isPresent());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.outbox_event WHERE kafka_key = ?",
                Integer.class, challenge.toString()));
    }

    @Test
    @DisplayName("Sin curso en el pedido, el contenido queda en el curso del Motor; recomponer no vuelve a preguntar")
    void theContentTakesTheEngineCohort() {
        when(origin.confirmFirstClaim(TestOrganizations.PRIMARY, challenge, TEACHER, null)).thenReturn(COHORT);
        when(courses.membershipOf(TestOrganizations.PRIMARY, COHORT, UUID.fromString(TEACHER)))
                .thenReturn(Optional.of(new CohortMembership(COHORT, CohortRole.PROFESSOR, true, true)));

        composer.compose(TestOrganizations.PRIMARY, TEACHER, request(null));
        composer.compose(TestOrganizations.PRIMARY, TEACHER, request(null));

        assertEquals(COHORT, contentRepository.findFirstByChallengeIdOrderByCreatedAtDesc(challenge).orElseThrow()
                .getCourseCohortId());
        verify(origin, times(1)).confirmFirstClaim(any(), any(), any(), any());
    }

    private ComposeContentRequest request(final UUID cohort) {
        return new ComposeContentRequest(challenge, List.of(new ContentItemRequest(versionId, 1,
                new BigDecimal("100.00"))), null, null, null, null, null, cohort, null, null, null);
    }
}
