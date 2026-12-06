package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.marketplace.ContentCopyRequest;
import ar.edu.utn.frc.tup.p4.dtos.marketplace.ContentCopyResponse;
import ar.edu.utn.frc.tup.p4.dtos.marketplace.ContentDescriptorResponse;
import ar.edu.utn.frc.tup.p4.entities.ChallengeOwnerEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentCopyEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemAuditEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.models.AuditOperation;
import ar.edu.utn.frc.tup.p4.models.ContentOwnerType;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeOwnerRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentCopyRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemAuditRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.services.ContentMarketplace;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HU107-CA1 - Tests unitarios de {@link JpaContentMarketplace} (HU89, contrato de la issue #82).
 *
 * <p>Los colaboradores se mockean y la revision es la real ({@link ContentRevision}). Cada rama afirma el
 * codigo de error o lo que se guardo, y lo que no se debe guardar.</p>
 */
@ExtendWith(MockitoExtension.class)
class JpaContentMarketplaceTest {

    /** Instante fijo de la copia. */
    private static final Instant NOW = Instant.parse("2026-10-20T12:00:00Z");

    /** El desafio publicado. */
    private static final UUID SOURCE_CHALLENGE = UUID.fromString("00000000-0000-0000-0000-0000000000a1");

    /** El desafio destino. */
    private static final UUID NEW_CHALLENGE = UUID.fromString("00000000-0000-0000-0000-0000000000b2");

    /** El profesor que copia. */
    private static final UUID TARGET = UUID.fromString("00000000-0000-0000-0000-0000000000c3");

    /** F-01: el autor original del contenido publicado. */
    private static final UUID SOURCE_AUTHOR = UUID.fromString("00000000-0000-0000-0000-0000000000d4");

    /** F-01: la cohorte destino de una copia. */
    private static final UUID DESTINATION_COHORT = UUID.fromString("00000000-0000-0000-0000-0000000000f6");

    /** Contenidos. */
    @Mock
    private ContentRepository contents;

    /** Copias confirmadas. */
    @Mock
    private ContentCopyRepository copies;

    /** Duenos de desafios. */
    @Mock
    private ChallengeOwnerRepository owners;

    /** Preguntas. */
    @Mock
    private ItemRepository items;

    /** Auditoria. */
    @Mock
    private ItemAuditRepository audits;

    /** Aviso de primer contenido. */
    @Mock
    private ContentPersistedNotifier notifier;

    /** Cursos: la cohorte destino. */
    @Mock
    private CourseBankGuard courseBankGuard;

    /** Servicio bajo prueba. */
    private JpaContentMarketplace marketplace;

    @BeforeEach
    void setUp() {
        marketplace = new JpaContentMarketplace(new ShuffleSeed("test-shuffle-secret"), contents, copies, owners, items, audits, notifier,
                JsonMapper.builder().build(), Clock.fixed(NOW, ZoneOffset.UTC), courseBankGuard);
    }

    /** El contenido publicado: DEFERRED, escala 10, orden aleatorio y dos preguntas (la segunda, de una copia). */
    private static ContentEntity publishedContent() {
        final Instant created = Instant.parse("2026-09-01T00:00:00Z");
        final ContentEntity source = new ContentEntity(TestOrganizations.PRIMARY, UUID.fromString("00000000-0000-0000-0000-0000000000d4"),
                SOURCE_AUTHOR.toString(), created);
        source.setChallengeId(SOURCE_CHALLENGE);
        source.setTotalPoints(new BigDecimal("100.00"));
        source.setCorrection(CorrectionMode.DEFERRED);
        source.setGradeScale(10);
        source.setShuffleQuestions(true);
        source.addItem(versionOf(1L, "Primera", "{\"hint\":\"uno\"}", "{\"value\":true}", created), 1,
                new BigDecimal("60.00"));
        source.addItem(versionOf(2L, "Segunda", "{\"hint\":\"dos\"}", "{\"value\":false}", created), 2,
                new BigDecimal("40.00"));
        return source;
    }

    private static ItemVersionEntity versionOf(final long itemId, final String statement, final String payload,
                                               final String criterion, final Instant created) {
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, "prof-author", created);
        item.setId(itemId);
        final ItemVersionEntity version = item.addVersion(statement, ItemType.TRUE_FALSE, payload, criterion, created);
        version.setId(itemId * 10);
        return version;
    }

    private static ContentCopyRequest request(final ContentEntity source) {
        return new ContentCopyRequest(ContentRevision.of(source), NEW_CHALLENGE, TARGET);
    }

    private static ContentCopyEntity confirmed(final ContentEntity source) {
        return new ContentCopyEntity(NEW_CHALLENGE, SOURCE_CHALLENGE, source.getId(), ContentRevision.of(source),
                TARGET.toString(), UUID.fromString("00000000-0000-0000-0000-0000000000e5"), NOW);
    }

    private void givenSource(final ContentEntity source) {
        when(contents.findTopByChallengeIdAndDeletedAtIsNullOrderByCreatedAtDesc(SOURCE_CHALLENGE))
                .thenReturn(Optional.of(source));
    }

    @Test
    @DisplayName("CUE-05 / HU89: el descriptor y la copia explican la misma bolsa sin exponer claves")
    void cue05DescriptorPreservesTheCopiedPool() {
        final ContentEntity source = publishedContent();
        source.getItems().getFirst().setPoints(new BigDecimal("40.00"));
        source.getItems().get(1).setPoints(new BigDecimal("60.00"));
        final var rule = source.addDrawRule(1, 1);
        source.getItems().get(1).setDrawRule(rule);
        source.addItem(versionOf(3L, "Otra candidata", "{}", "{\"correct_value\":true}", NOW),
                3, new BigDecimal("60.00")).setDrawRule(rule);
        when(contents.findFirstByChallengeIdAndDeletedAtIsNullOrderByCreatedAtDesc(SOURCE_CHALLENGE))
                .thenReturn(Optional.of(source));
        final var json = JsonMapper.builder().build().valueToTree(marketplace.describe(SOURCE_CHALLENGE));
        assertThat(json.path("shuffle_questions").asBoolean()).isTrue();
        assertThat(json.path("draw_rules").get(0).path("draw_count").asInt()).isEqualTo(1);
        assertThat(json.path("draw_rules").get(0).path("rule").asInt()).isEqualTo(1);
        assertThat(json.path("questions").get(0).has("draw_rule")).isFalse();
        assertThat(json.path("questions").get(1).path("draw_rule").asInt()).isEqualTo(1);
        assertThat(json.path("questions").get(2).path("draw_rule").asInt()).isEqualTo(1);
        assertThat(json.toString()).doesNotContain("criterion", "correct_value");
        givenSource(source);
        when(items.saveAll(any())).thenAnswer(call -> call.getArgument(0));
        when(contents.save(any(ContentEntity.class))).thenAnswer(call -> call.getArgument(0));
        marketplace.copy(SOURCE_CHALLENGE, request(source));
        final ArgumentCaptor<ContentEntity> copied = ArgumentCaptor.forClass(ContentEntity.class);
        verify(contents).save(copied.capture());
        final ContentEntity copy = copied.getValue();
        assertThat(copy.isShuffleQuestions()).isTrue();
        assertThat(copy.getDrawRules()).singleElement().satisfies(copiedRule -> {
            assertThat(copiedRule.getRuleNumber()).isEqualTo(json.path("draw_rules").get(0).path("rule").asInt());
            assertThat(copiedRule.getDrawCount()).isEqualTo(json.path("draw_rules").get(0).path("draw_count").asInt());
        });
        assertThat(copy.getItems()).filteredOn(question -> question.getDrawRule() != null).hasSize(2);
        assertThat(copy.getItems().getFirst().getPoints().add(copy.getItems().get(1).getPoints()))
                .isEqualByComparingTo(source.getTotalPoints());
    }

    @Test
    @DisplayName("HU107-CA1 · HU89: copiar guarda dueno, preguntas copiadas, auditoria, contenido y registro en una sola vuelta")
    void copy_aNewDestination_savesEverythingAndNotifies() {
        final ContentEntity source = publishedContent();
        givenSource(source);
        when(copies.findById(NEW_CHALLENGE)).thenReturn(Optional.empty());
        when(owners.existsById(NEW_CHALLENGE)).thenReturn(false);
        final AtomicLong ids = new AtomicLong(500);
        when(items.saveAll(any())).thenAnswer(call -> {
            final List<ItemEntity> saved = call.getArgument(0);
            saved.forEach(item -> item.setId(ids.incrementAndGet()));
            return saved;
        });
        when(contents.save(any(ContentEntity.class))).thenAnswer(call -> call.getArgument(0));

        final ContentMarketplace.Copy result = marketplace.copy(SOURCE_CHALLENGE, request(source));

        assertThat(result.created()).isTrue();
        assertThat(result.copy().challengeId()).isEqualTo(NEW_CHALLENGE);
        assertThat(result.copy().authorId()).isEqualTo(TARGET.toString());
        final ArgumentCaptor<ChallengeOwnerEntity> owner = ArgumentCaptor.forClass(ChallengeOwnerEntity.class);
        verify(owners).saveAndFlush(owner.capture());
        assertThat(owner.getValue().getChallengeId()).isEqualTo(NEW_CHALLENGE);
        assertThat(owner.getValue().getAuthorId()).isEqualTo(TARGET.toString());
        assertThat(owner.getValue().getClaimedAt()).isEqualTo(NOW);

        @SuppressWarnings("unchecked")
        final ArgumentCaptor<List<ItemEntity>> copiedItems = ArgumentCaptor.forClass(List.class);
        verify(items).saveAll(copiedItems.capture());
        assertThat(copiedItems.getValue()).hasSize(2).allSatisfy(item -> {
            assertThat(item.isCopy()).isTrue();
            assertThat(item.getAuthorId()).isEqualTo(TARGET.toString());
        });
        assertThat(copiedItems.getValue()).extracting(item -> item.getLatestVersion().getStatement())
                .containsExactly("Primera", "Segunda");

        @SuppressWarnings("unchecked")
        final ArgumentCaptor<List<ItemAuditEntity>> audited = ArgumentCaptor.forClass(List.class);
        verify(audits).saveAll(audited.capture());
        assertThat(audited.getValue()).extracting(ItemAuditEntity::getItemId).containsExactly(501L, 502L);
        assertThat(audited.getValue()).allSatisfy(audit -> {
            assertThat(audit.getOperation()).isEqualTo(AuditOperation.CREATE);
            assertThat(audit.getAuthorId()).isEqualTo(TARGET.toString());
        });

        final ArgumentCaptor<ContentEntity> content = ArgumentCaptor.forClass(ContentEntity.class);
        verify(contents).save(content.capture());
        final ContentEntity copy = content.getValue();
        assertThat(copy.getChallengeId()).isEqualTo(NEW_CHALLENGE);
        assertThat(copy.getAuthorId()).isEqualTo(TARGET.toString());
        assertThat(copy.getTotalPoints()).isEqualByComparingTo("100.00");
        assertThat(copy.getCorrection()).isEqualTo(CorrectionMode.DEFERRED);
        assertThat(copy.getGradeScale()).isEqualTo(10);
        assertThat(copy.isShuffleQuestions()).isTrue();
        assertThat(copy.getItems()).extracting(item -> item.getPoints().toPlainString()).containsExactly("60.00", "40.00");
        assertThat(copy.getItems()).extracting(item -> item.getOrder()).containsExactly(1, 2);
        assertThat(result.copy().contentId()).isEqualTo(copy.getId());
        assertThat(copy.getOwnerType()).isEqualTo(ContentOwnerType.TEACHER);
        assertThat(copy.getOwnerId()).isEqualTo(TARGET);
        assertThat(copy.getCourseCohortId()).isNull();
        assertThat(copy.getCreatedBy()).isEqualTo(TARGET);
        assertThat(copy.getLastEditedBy()).isEqualTo(TARGET);
        assertThat(copy.getSourceChallengeId()).isEqualTo(SOURCE_CHALLENGE);
        assertThat(copy.getSourceVersion()).isEqualTo(ContentRevision.of(source));
        assertThat(copy.getSourceAuthorId()).isEqualTo(SOURCE_AUTHOR);

        final ArgumentCaptor<ContentCopyEntity> registry = ArgumentCaptor.forClass(ContentCopyEntity.class);
        verify(copies).saveAndFlush(registry.capture());
        assertThat(registry.getValue().getSourceRevision()).isEqualTo(ContentRevision.of(source));
        assertThat(registry.getValue().getSourceChallengeId()).isEqualTo(SOURCE_CHALLENGE);
        assertThat(registry.getValue().getDestinationCourseCohortId()).isNull();
        assertThat(registry.getValue().getContentId()).isEqualTo(copy.getId());
        verify(notifier).contentPersisted(copy);
    }

    @Test
    @DisplayName("F-01: copiar a una cohorte destino deja la copia en la cohorte, con provenance del origen")
    void copy_toACohortDestinationOwnsTheCopyForTheCohort() {
        final ContentEntity source = publishedContent();
        givenSource(source);
        when(copies.findById(NEW_CHALLENGE)).thenReturn(Optional.empty());
        when(owners.existsById(NEW_CHALLENGE)).thenReturn(false);
        when(items.saveAll(any())).thenAnswer(call -> call.getArgument(0));
        when(contents.save(any(ContentEntity.class))).thenAnswer(call -> call.getArgument(0));
        final ContentCopyRequest request = new ContentCopyRequest(ContentRevision.of(source), NEW_CHALLENGE, TARGET,
                DESTINATION_COHORT);

        final ContentMarketplace.Copy result = marketplace.copy(SOURCE_CHALLENGE, request);

        assertThat(result.created()).isTrue();
        final ArgumentCaptor<ContentEntity> content = ArgumentCaptor.forClass(ContentEntity.class);
        verify(contents).save(content.capture());
        final ContentEntity copy = content.getValue();
        assertThat(copy.getOwnerType()).isEqualTo(ContentOwnerType.COHORT);
        assertThat(copy.getOwnerId()).isEqualTo(DESTINATION_COHORT);
        assertThat(copy.getCourseCohortId()).isEqualTo(DESTINATION_COHORT);
        assertThat(copy.getChallengeId()).isEqualTo(NEW_CHALLENGE);
        assertThat(copy.getCreatedBy()).isEqualTo(TARGET);
        assertThat(copy.getSourceChallengeId()).isEqualTo(SOURCE_CHALLENGE);
        assertThat(copy.getSourceVersion()).isEqualTo(ContentRevision.of(source));
        assertThat(copy.getSourceAuthorId()).isEqualTo(SOURCE_AUTHOR);
        final ArgumentCaptor<ContentCopyEntity> registry = ArgumentCaptor.forClass(ContentCopyEntity.class);
        verify(copies).saveAndFlush(registry.capture());
        assertThat(registry.getValue().getDestinationCourseCohortId()).isEqualTo(DESTINATION_COHORT);
    }

    @Test
    @DisplayName("F-01: con la organizacion de la peticion, Cursos se consulta antes de bloquear el origen")
    void copy_toACohortAsksCoursesBeforeLockingTheSource() {
        final ContentEntity source = publishedContent();
        givenSource(source);
        when(copies.findById(NEW_CHALLENGE)).thenReturn(Optional.empty());
        when(owners.existsById(NEW_CHALLENGE)).thenReturn(false);
        when(items.saveAll(any())).thenAnswer(call -> call.getArgument(0));
        when(contents.save(any(ContentEntity.class))).thenAnswer(call -> call.getArgument(0));
        final ContentCopyRequest request = new ContentCopyRequest(ContentRevision.of(source), NEW_CHALLENGE, TARGET,
                DESTINATION_COHORT);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new GatewayPrincipal("service", "engine-challenge-service", TestOrganizations.PRIMARY), null,
                List.of()));
        try {
            marketplace.copy(SOURCE_CHALLENGE, request);
        } finally {
            SecurityContextHolder.clearContext();
        }

        final InOrder order = inOrder(courseBankGuard, contents);
        order.verify(courseBankGuard).requireWriter(TestOrganizations.PRIMARY, DESTINATION_COHORT, TARGET.toString());
        order.verify(contents).findTopByChallengeIdAndDeletedAtIsNullOrderByCreatedAtDesc(SOURCE_CHALLENGE);
        verify(courseBankGuard, org.mockito.Mockito.times(1)).requireWriter(any(), any(), any());
    }

    @Test
    @DisplayName("F-01: una cohorte destino que Cursos rechaza no copia nada ni deja dueno")
    void copy_toACohortCoursesRejectsCopiesNothing() {
        final ContentEntity source = publishedContent();
        givenSource(source);
        when(copies.findById(NEW_CHALLENGE)).thenReturn(Optional.empty());
        org.mockito.Mockito.doThrow(new TheoryException(TheoryErrorCode.FORBIDDEN, CourseBankGuard.REJECTION))
                .when(courseBankGuard).requireWriter(TestOrganizations.PRIMARY, DESTINATION_COHORT,
                        TARGET.toString());
        final ContentCopyRequest request = new ContentCopyRequest(ContentRevision.of(source), NEW_CHALLENGE, TARGET,
                DESTINATION_COHORT);

        assertThatThrownBy(() -> marketplace.copy(SOURCE_CHALLENGE, request)).isInstanceOf(TheoryException.class);

        verify(owners, never()).saveAndFlush(any());
        verify(contents, never()).save(any(ContentEntity.class));
    }

    @Test
    @DisplayName("F-01: un reintento que cambia la cohorte destino responde destination_taken")
    void copy_aReplayWithAnotherDestinationCohortIsTaken() {
        final ContentEntity source = publishedContent();
        final ContentCopyEntity previous = confirmed(source);
        when(copies.findById(NEW_CHALLENGE)).thenReturn(Optional.of(previous));

        assertThatThrownBy(() -> marketplace.copy(SOURCE_CHALLENGE, new ContentCopyRequest(
                ContentRevision.of(source), NEW_CHALLENGE, TARGET, DESTINATION_COHORT)))
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_CONTENT_COPY_DESTINATION_TAKEN);
                    assertThat(ex.getReason()).isEqualTo(JpaContentMarketplace.DESTINATION_TAKEN);
                });
        verify(contents, never()).findTopByChallengeIdAndDeletedAtIsNullOrderByCreatedAtDesc(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU89: un reintento con los mismos datos devuelve la copia que ya se hizo, sin mirar el origen")
    void copy_aRetryOfAConfirmedCopy_replaysWithoutLookingAtTheSource() {
        final ContentEntity source = publishedContent();
        final ContentCopyEntity previous = confirmed(source);
        when(copies.findById(NEW_CHALLENGE)).thenReturn(Optional.of(previous));

        final ContentMarketplace.Copy result = marketplace.copy(SOURCE_CHALLENGE, request(source));

        assertThat(result.created()).isFalse();
        assertThat(result.copy().contentId()).isEqualTo(previous.getContentId());
        verify(contents, never()).findTopByChallengeIdAndDeletedAtIsNullOrderByCreatedAtDesc(any());
        verify(owners, never()).saveAndFlush(any());
        verify(copies, never()).saveAndFlush(any());
    }

    @ParameterizedTest(name = "[{index}] cambia {0}")
    @CsvSource({"el desafio origen", "la revision", "el profesor"})
    @DisplayName("HU107-CA1 · HU89: el destino ya copiado con otros datos responde destination_taken")
    void copy_aReplayWithDifferentData_isDestinationTaken(final String changed) {
        final ContentEntity source = publishedContent();
        final ContentCopyEntity previous = confirmed(source);
        when(copies.findById(NEW_CHALLENGE)).thenReturn(Optional.of(previous));
        final UUID challenge = "el desafio origen".equals(changed) ? UUID.randomUUID() : SOURCE_CHALLENGE;
        final String revision = "la revision".equals(changed) ? "sha256:otra" : ContentRevision.of(source);
        final UUID professor = "el profesor".equals(changed) ? UUID.randomUUID() : TARGET;

        assertThatThrownBy(() -> marketplace.copy(challenge, new ContentCopyRequest(revision, NEW_CHALLENGE, professor)))
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_CONTENT_COPY_DESTINATION_TAKEN);
                    assertThat(ex.getReason()).isEqualTo(JpaContentMarketplace.DESTINATION_TAKEN);
                });
    }

    @Test
    @DisplayName("HU107-CA1 · HU89: una copia dada de baja no cuenta: se busca el origen y, sin contenido, es 404")
    void copy_aDeletedPreviousCopyDoesNotCount() {
        final ContentEntity source = publishedContent();
        final ContentCopyEntity deleted = confirmed(source);
        deleted.markDeleted(NOW);
        when(copies.findById(NEW_CHALLENGE)).thenReturn(Optional.of(deleted));
        when(contents.findTopByChallengeIdAndDeletedAtIsNullOrderByCreatedAtDesc(SOURCE_CHALLENGE))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> marketplace.copy(SOURCE_CHALLENGE, request(source)))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(ex.getReason()).isEqualTo("el desafio no tiene contenido teorico");
                });
        verify(owners, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU89: si otra copia identica gano el bloqueo, esta se contesta como reintento (200), sin escribir")
    void copy_whenTheSameCopyWonTheLock_isAReplay() {
        final ContentEntity source = publishedContent();
        final ContentCopyEntity winner = confirmed(source);
        givenSource(source);
        when(copies.findById(NEW_CHALLENGE)).thenReturn(Optional.empty()).thenReturn(Optional.of(winner));

        final ContentMarketplace.Copy result = marketplace.copy(SOURCE_CHALLENGE, request(source));

        assertThat(result.created()).isFalse();
        assertThat(result.copy().contentId()).isEqualTo(winner.getContentId());
        verify(owners, never()).saveAndFlush(any());
        verify(items, never()).saveAll(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU89: si el contenido cambio desde que el motor congelo la revision, la copia se rechaza")
    void copy_withAStaleRevision_isRejectedWithoutWriting() {
        final ContentEntity source = publishedContent();
        givenSource(source);
        when(copies.findById(NEW_CHALLENGE)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> marketplace.copy(SOURCE_CHALLENGE,
                new ContentCopyRequest("sha256:vieja", NEW_CHALLENGE, TARGET)))
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_CONTENT_COPY_STALE_REVISION);
                    assertThat(ex.getReason()).isEqualTo(JpaContentMarketplace.STALE_REVISION);
                });
        verify(owners, never()).saveAndFlush(any());
        verify(items, never()).saveAll(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU89 / HU64: un destino que ya tiene dueno ya tiene contenido propio y no se pisa")
    void copy_aDestinationThatAlreadyHasAnOwner_isTaken() {
        final ContentEntity source = publishedContent();
        givenSource(source);
        when(copies.findById(NEW_CHALLENGE)).thenReturn(Optional.empty());
        when(owners.existsById(NEW_CHALLENGE)).thenReturn(true);

        assertThatThrownBy(() -> marketplace.copy(SOURCE_CHALLENGE, request(source)))
                .isInstanceOfSatisfying(TheoryException.class, ex ->
                        assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_CONTENT_COPY_DESTINATION_TAKEN));
        verify(owners, never()).saveAndFlush(any());
        verify(items, never()).saveAll(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU89: dos copias simultaneas al mismo destino: la que pierde el dueno responde destination_taken")
    void copy_whenTheOwnerClaimRaces_isTakenWithTheCause() {
        final ContentEntity source = publishedContent();
        givenSource(source);
        when(copies.findById(NEW_CHALLENGE)).thenReturn(Optional.empty());
        when(owners.existsById(NEW_CHALLENGE)).thenReturn(false);
        final DataIntegrityViolationException race = new DataIntegrityViolationException("pk challenge_owner");
        when(owners.saveAndFlush(any(ChallengeOwnerEntity.class))).thenThrow(race);

        assertThatThrownBy(() -> marketplace.copy(SOURCE_CHALLENGE, request(source)))
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_CONTENT_COPY_DESTINATION_TAKEN);
                    assertThat(ex.getCause()).isSameAs(race);
                });
        verify(items, never()).saveAll(any());
        verify(notifier, never()).contentPersisted(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU89: si el registro de la copia choca con el indice, responde destination_taken y no avisa al motor")
    void copy_whenTheRegistryRaces_isTakenAndDoesNotNotify() {
        final ContentEntity source = publishedContent();
        givenSource(source);
        when(copies.findById(NEW_CHALLENGE)).thenReturn(Optional.empty());
        when(items.saveAll(any())).thenAnswer(call -> {
            final List<ItemEntity> saved = call.getArgument(0);
            saved.forEach(item -> item.setId(1L));
            return saved;
        });
        when(contents.save(any(ContentEntity.class))).thenAnswer(call -> call.getArgument(0));
        final DataIntegrityViolationException race = new DataIntegrityViolationException("pk content_copies");
        when(copies.saveAndFlush(any(ContentCopyEntity.class))).thenThrow(race);

        assertThatThrownBy(() -> marketplace.copy(SOURCE_CHALLENGE, request(source)))
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_CONTENT_COPY_DESTINATION_TAKEN);
                    assertThat(ex.getCause()).isSameAs(race);
                });
        verify(notifier, never()).contentPersisted(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU89: la consulta de la copia devuelve la viva, y nada si no hay o fue dada de baja")
    void findCopy_returnsOnlyALiveCopy() {
        final ContentEntity source = publishedContent();
        final UUID missing = UUID.randomUUID();
        final UUID removed = UUID.randomUUID();
        final ContentCopyEntity live = confirmed(source);
        final ContentCopyEntity deleted = confirmed(source);
        deleted.markDeleted(NOW);
        when(copies.findById(NEW_CHALLENGE)).thenReturn(Optional.of(live));
        when(copies.findById(missing)).thenReturn(Optional.empty());
        when(copies.findById(removed)).thenReturn(Optional.of(deleted));

        assertThat(marketplace.findCopy(NEW_CHALLENGE)).hasValueSatisfying(response -> {
            assertThat(response.challengeId()).isEqualTo(NEW_CHALLENGE);
            assertThat(response.contentId()).isEqualTo(live.getContentId());
            assertThat(response.authorId()).isEqualTo(TARGET.toString());
        });
        assertThat(marketplace.findCopy(missing)).isEmpty();
        assertThat(marketplace.findCopy(removed)).isEmpty();
    }

    @Test
    @DisplayName("HU107-CA1 · HU89: la vista previa trae la revision y las preguntas vivas, sin la clave de correccion")
    void describe_returnsTheRevisionAndTheQuestionsWithoutTheKey() {
        final ContentEntity source = publishedContent();
        source.getItems().get(1).markDeleted(NOW);
        when(contents.findFirstByChallengeIdAndDeletedAtIsNullOrderByCreatedAtDesc(SOURCE_CHALLENGE))
                .thenReturn(Optional.of(source));

        final ContentDescriptorResponse descriptor = marketplace.describe(SOURCE_CHALLENGE);

        assertThat(descriptor.challengeId()).isEqualTo(SOURCE_CHALLENGE);
        assertThat(descriptor.contentId()).isEqualTo(source.getId());
        assertThat(descriptor.sourceRevision()).isEqualTo(ContentRevision.of(source));
        assertThat(descriptor.correction()).isEqualTo(CorrectionMode.DEFERRED);
        assertThat(descriptor.gradeScale()).isEqualTo(10);
        assertThat(descriptor.questions()).singleElement().satisfies(question -> {
            assertThat(question.order()).isEqualTo(1);
            assertThat(question.points()).isEqualByComparingTo("60.00");
            assertThat(question.statement()).isEqualTo("Primera");
            assertThat(question.payload().isEmpty()).isTrue();
            assertThat(question.payload().has("value")).isFalse();
        });
    }

    @Test
    @DisplayName("HU107-CA1 · HU89: describir un desafio sin contenido vigente responde 404")
    void describe_withoutContent_isNotFound() {
        when(contents.findFirstByChallengeIdAndDeletedAtIsNullOrderByCreatedAtDesc(SOURCE_CHALLENGE))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> marketplace.describe(SOURCE_CHALLENGE))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(ex.getReason()).isEqualTo("el desafio no tiene contenido teorico");
                });
    }
}
