package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposedContentResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.ContentOwnerType;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeOwnerRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import ar.edu.utn.frc.tup.p4.services.G02Port;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * HU14 - La composicion contra el banco de verdad: los escenarios BDD de la
 * historia, sobre las tablas de HU10 y las de V6.
 */
@SpringBootTest
@Transactional
class BankContentComposerTest {

    private static final String TEACHER = "42";
    private static final String ANOTHER_TEACHER = "77";
    private static final java.util.UUID CHALLENGE = java.util.UUID.fromString("8f14e45f-ceea-467a-9a36-dedd4b3b7e11");

    @Autowired
    private ContentComposer composer;

    @Autowired
    private ItemRepository itemRepository;

    @Autowired
    private ContentRepository contentRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository outbox;

    @Autowired
    private ChallengeOwnerRepository owners;

    /** F-01: la cohorte del contenido la decide Cursos; en este test se simula. */
    @MockitoBean
    private G02Port courses;

    private ItemVersionEntity first;
    private ItemVersionEntity second;
    private ItemVersionEntity third;

    @BeforeEach
    void aTeacherWithThreeOwnQuestions() {
        first = ownQuestion(TEACHER, "Que es un puerto");
        second = ownQuestion(TEACHER, "Que es un adaptador");
        third = ownQuestion(TEACHER, "Para que sirve una migracion");
    }

    /**
     * Escenario 1 - Composicion valida: 201 con contenidoId, el puntaje total
     * igual a la suma y la correccion calculada (CA1, CA4).
     */
    @Test
    @DisplayName("Escenario 1: componer con tres preguntas propias devuelve id, suma y correccion")
    void composingThreeOwnQuestionsAnswersIdTotalAndCorrection() {
        ComposedContentResponse composed = composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(CHALLENGE, List.of(
                new ContentItemRequest(first.getId(), 1, new BigDecimal("33.33")),
                new ContentItemRequest(second.getId(), 2, new BigDecimal("33.33")),
                new ContentItemRequest(third.getId(), 3, new BigDecimal("33.34")))));

        // 33,33 + 33,33 + 33,34: el reparto entre tres que con enteros no existiria (CI-69)
        assertEquals(0, new BigDecimal("100.00").compareTo(composed.totalPoints()));
        assertEquals(CorrectionMode.IMMEDIATE, composed.correction());
        assertTrue(contentRepository.findById(composed.contentId()).isPresent());
    }

    /**
     * CA4 - El orden que se envia es el que se persiste. Desde HU50 (CI-72) lo que se
     * persiste es una copia de la version pedida, y la copia dice de cual salio.
     */
    @Test
    @DisplayName("El orden y el puntaje enviados son los que quedan guardados")
    void theOrderAndPointsSentAreTheOnesStored() {
        ComposedContentResponse composed = composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(CHALLENGE, List.of(
                new ContentItemRequest(third.getId(), 1, new BigDecimal("40.00")),
                new ContentItemRequest(first.getId(), 2, new BigDecimal("60.00")))));
        entityManager.flush();
        entityManager.clear();

        ContentEntity stored = contentRepository.findById(composed.contentId()).orElseThrow();
        List<ContentItemEntity> items = stored.getItems();
        assertEquals(2, items.size());
        assertEquals(third.getId(), items.get(0).getItemVersion().getItem().getSourceItemVersionId());
        assertEquals(1, items.get(0).getOrder().intValue());
        assertEquals(0, new BigDecimal("40.00").compareTo(items.get(0).getPoints()));
        assertEquals(first.getId(), items.get(1).getItemVersion().getItem().getSourceItemVersionId());
        assertEquals(2, items.get(1).getOrder().intValue());
        assertEquals(TEACHER, stored.getAuthorId());
    }

    /**
     * Escenario 2 - Una pregunta ajena frena la composicion: se rechaza, no se
     * crea ningun contenido y la respuesta no revela el enunciado (CA2).
     */
    @Test
    @DisplayName("Escenario 2: una pregunta de otro profesor rechaza y no persiste nada")
    void aQuestionFromAnotherTeacherIsRejectedAndNothingIsStored() {
        ItemVersionEntity foreign = ownQuestion(ANOTHER_TEACHER, "Enunciado que no se puede ver");

        ResponseStatusException rejected = assertThrows(ResponseStatusException.class,
                () -> composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(CHALLENGE, List.of(
                        new ContentItemRequest(first.getId(), 1, new BigDecimal("50.00")),
                        new ContentItemRequest(foreign.getId(), 2, new BigDecimal("50.00"))))));

        assertEquals(HttpStatus.FORBIDDEN, rejected.getStatusCode());
        assertTrue(!rejected.getReason().contains("Enunciado que no se puede ver"));
        assertEquals(0, contentRepository.count());
        // Palabra por palabra el mismo mensaje que recibe una pregunta que no
        // existe: si algun dia se separan, el endpoint pasa a contestar cuales
        // ids hay en el banco de otro profesor.
        assertEquals("la pregunta " + foreign.getId() + " no esta en tu banco", rejected.getReason());
    }

    /**
     * Una version que no existe recibe exactamente la misma respuesta que una
     * ajena: el endpoint no sirve para averiguar que ids hay en el banco.
     */
    @Test
    @DisplayName("Una pregunta inexistente se rechaza igual que una ajena")
    void aQuestionThatDoesNotExistIsRejectedTheSameWay() {
        ResponseStatusException rejected = assertThrows(ResponseStatusException.class,
                () -> composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(CHALLENGE, List.of(
                        new ContentItemRequest(999_999L, 1, new BigDecimal("100.00"))))));

        assertEquals(HttpStatus.FORBIDDEN, rejected.getStatusCode());
        assertEquals("la pregunta 999999 no esta en tu banco", rejected.getReason());
        assertEquals(0, contentRepository.count());
    }

    /**
     * CI-69 - Los puntajes tienen que sumar exactamente 100: ni 99 ni 101. El
     * front muestra la suma en vivo, asi que llegar con otra cosa es un error del
     * cliente y no del profesor.
     */
    @Test
    @DisplayName("CI-69: una composicion que no suma 100 se rechaza y no persiste nada")
    void aCompositionThatDoesNotAddUpToAHundredIsRejected() {
        ResponseStatusException rejected = assertThrows(ResponseStatusException.class,
                () -> composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(CHALLENGE, List.of(
                        new ContentItemRequest(first.getId(), 1, new BigDecimal("50.00")),
                        new ContentItemRequest(second.getId(), 2, new BigDecimal("49.98"))))));

        // HU49 CA2: 422 con la clave i18n y la suma actual, ya no 400.
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, rejected.getStatusCode());
        assertEquals("points: content.points.total_mismatch; sum: 99.98; tolerance: 0.010", rejected.getReason());
        assertEquals(0, contentRepository.count());
    }

    /**
     * El reparto de tres que con puntajes enteros no se podria expresar: es el
     * caso que motivo la revision de CI-69.
     */
    @Test
    @DisplayName("CI-69: 33,33 + 33,33 + 33,34 suma 100 y se acepta")
    void theThreeWayShareThatIntegersCouldNotExpressIsAccepted() {
        ComposedContentResponse composed = composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(CHALLENGE, List.of(
                new ContentItemRequest(first.getId(), 1, new BigDecimal("33.33")),
                new ContentItemRequest(second.getId(), 2, new BigDecimal("33.33")),
                new ContentItemRequest(third.getId(), 3, new BigDecimal("33.34")))));

        assertEquals(0, new BigDecimal("100.00").compareTo(composed.totalPoints()));
        assertEquals(1, contentRepository.count());
    }

    /**
     * Escenario 3 - Una pregunta dada de baja frena la composicion, y la
     * respuesta dice cual es (CA2).
     *
     * <p>A diferencia de la ajena, esta si se nombra: la pregunta es del
     * profesor y tiene derecho a saber cual de las que eligio ya no sirve. La
     * baja vive en el item, no en la version (HU11).</p>
     */
    @Test
    @DisplayName("Escenario 3: una pregunta dada de baja rechaza e indica cual es")
    void aQuestionThatWasLogicallyDeletedIsRejectedAndNamed() {
        ItemEntity item = first.getItem();
        item.setDeletedAt(Instant.now());
        itemRepository.save(item);
        entityManager.flush();

        ResponseStatusException rejected = assertThrows(ResponseStatusException.class,
                () -> composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(CHALLENGE, List.of(
                        new ContentItemRequest(first.getId(), 1, new BigDecimal("50.00")),
                        new ContentItemRequest(second.getId(), 2, new BigDecimal("50.00"))))));

        assertEquals(HttpStatus.BAD_REQUEST, rejected.getStatusCode());
        assertEquals("la pregunta " + first.getId() + " esta dada de baja", rejected.getReason());
        assertEquals(0, contentRepository.count());
    }

    /**
     * Una version anterior de una pregunta dada de baja tampoco entra: la baja es
     * del item y alcanza a todas sus versiones.
     */
    @Test
    @DisplayName("Ninguna version de una pregunta dada de baja se puede componer")
    void noVersionOfADeletedQuestionCanBeComposed() {
        ItemEntity item = first.getItem();
        ItemVersionEntity newerVersion = item.addVersion("Una edicion posterior", ItemType.MULTIPLE_CHOICE,
                "{\"options\":[\"a\",\"b\"]}", "{\"correct_index\":0}", Instant.now());
        item.setDeletedAt(Instant.now());
        itemRepository.save(item);
        entityManager.flush();

        assertThrows(ResponseStatusException.class,
                () -> composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(CHALLENGE, List.of(
                        new ContentItemRequest(newerVersion.getId(), 1, new BigDecimal("100.00"))))));
        assertEquals(0, contentRepository.count());
    }

    /**
     * Escenario 4 - CI-73: hoy las preguntas del banco son todas autocorregibles,
     * asi que el modo que sale es IMMEDIATE y nunca el que declare el cliente
     * (que ni siquiera tiene donde viajar en el pedido).
     */
    @Test
    @DisplayName("Escenario 4: la correccion la calcula el servicio, no el cliente")
    void ci73TheCorrectionIsCalculatedFromTheQuestions() {
        ComposedContentResponse composed = composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(CHALLENGE, List.of(
                new ContentItemRequest(first.getId(), 1, new BigDecimal("100.00")))));
        entityManager.flush();
        entityManager.clear();

        assertEquals(CorrectionMode.IMMEDIATE, composed.correction());
        assertEquals(CorrectionMode.IMMEDIATE,
                contentRepository.findById(composed.contentId()).orElseThrow().getCorrection());
    }

    /**
     * El contenido guarda quien lo compuso y cuando (CA extra).
     */
    @Test
    @DisplayName("El contenido guarda quien lo compuso y cuando")
    void theContentStoresWhoComposedItAndWhen() {
        Instant before = Instant.now();

        ComposedContentResponse composed = composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(CHALLENGE, List.of(
                new ContentItemRequest(first.getId(), 1, new BigDecimal("100.00")))));

        ContentEntity stored = contentRepository.findById(composed.contentId()).orElseThrow();
        assertEquals(TEACHER, stored.getAuthorId());
        assertTrue(!stored.getCreatedAt().isBefore(before.minusSeconds(1)));
    }

    /**
     * HU64 CA1, CA2 - El alta guarda el challengeId y escribe
     * THEORETICAL_CONTENT_PERSISTED con {challengeId, contentId} y clave challengeId.
     */
    @Test
    @DisplayName("HU64: el primer contenido de un desafio escribe el evento en el outbox")
    void theFirstContentOfAChallengeWritesTheEvent() {
        java.util.UUID challenge = java.util.UUID.randomUUID();

        ComposedContentResponse composed = composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(challenge, List.of(
                new ContentItemRequest(first.getId(), 1, new BigDecimal("100.00")))));

        assertEquals(challenge, contentRepository.findById(composed.contentId()).orElseThrow().getChallengeId());
        List<ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity> events = eventsOf(challenge);
        assertEquals(1, events.size());
        assertEquals("THEORETICAL_CONTENT_PERSISTED", events.get(0).getEventType());
        assertTrue(events.get(0).getPayload().contains("\"challenge_id\":\"" + challenge + "\""));
        assertTrue(events.get(0).getPayload().contains("\"content_id\":\"" + composed.contentId() + "\""));
        // CA4: el evento nunca lleva la consigna ni la clave.
        assertTrue(!events.get(0).getPayload().contains("correct_index"));
        assertTrue(!events.get(0).getPayload().contains("Que es un puerto"));
    }

    /**
     * HU64 CA3 - Un segundo contenido para el mismo desafio no repite el evento.
     */
    @Test
    @DisplayName("HU64: el segundo contenido del mismo desafio no repite el evento")
    void aSecondContentForTheSameChallengeDoesNotRepeatTheEvent() {
        java.util.UUID challenge = java.util.UUID.randomUUID();
        composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(challenge, List.of(
                new ContentItemRequest(first.getId(), 1, new BigDecimal("100.00")))));
        entityManager.flush();

        composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(challenge, List.of(
                new ContentItemRequest(second.getId(), 1, new BigDecimal("100.00")))));

        assertEquals(1, eventsOf(challenge).size());
    }

    /**
     * Review del PR #27 - Un profesor no puede componer sobre el desafio de otro:
     * los intentos nuevos del dueno recibirian el cuestionario ajeno.
     */
    @Test
    @DisplayName("HU64: componer sobre el desafio de otro profesor da 403 y no guarda nada")
    void composingOnAnotherTeachersChallengeIsForbidden() {
        java.util.UUID challenge = java.util.UUID.randomUUID();
        composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(challenge, List.of(
                new ContentItemRequest(first.getId(), 1, new BigDecimal("100.00")))));
        entityManager.flush();
        ItemVersionEntity foreign = ownQuestion(ANOTHER_TEACHER, "Que es un bean");
        long contentsBefore = contentRepository.count();

        ResponseStatusException rejected = assertThrows(ResponseStatusException.class, () ->
                composer.compose(TestOrganizations.PRIMARY, ANOTHER_TEACHER, new ComposeContentRequest(challenge, List.of(
                        new ContentItemRequest(foreign.getId(), 1, new BigDecimal("100.00"))))));

        assertEquals(HttpStatus.NOT_FOUND, rejected.getStatusCode());
        assertEquals(contentsBefore, contentRepository.count());
        assertEquals(1, eventsOf(challenge).size());
    }

    /**
     * El dueno si puede volver a componer su desafio: el contenido nuevo pasa a ser el vigente.
     */
    @Test
    @DisplayName("HU64: el dueno del desafio puede componerlo de nuevo")
    void theOwnerCanComposeTheChallengeAgain() {
        java.util.UUID challenge = java.util.UUID.randomUUID();
        composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(challenge, List.of(
                new ContentItemRequest(first.getId(), 1, new BigDecimal("100.00")))));
        entityManager.flush();

        ComposedContentResponse again = composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(challenge, List.of(
                new ContentItemRequest(second.getId(), 1, new BigDecimal("100.00")))));

        assertEquals(again.contentId(),
                contentRepository.findFirstByChallengeIdOrderByCreatedAtDesc(challenge).orElseThrow().getId());
    }

    private List<ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity> eventsOf(final java.util.UUID challenge) {
        entityManager.flush();
        return outbox.findAll().stream().filter(event -> challenge.toString().equals(event.getKafkaKey())).toList();
    }

    /**
     * HU13 - CI-73: con una sola respuesta abierta, el contenido entero se corrige
     * diferido, y queda guardado asi.
     */
    @Test
    @DisplayName("HU13: un contenido con una respuesta abierta se compone DEFERRED")
    void aContentWithAnOpenAnswerIsComposedDeferred() {
        ItemVersionEntity open = ownOpenQuestion(TEACHER, "Explica la inversion de dependencias");

        ComposedContentResponse composed = composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(CHALLENGE, List.of(
                new ContentItemRequest(first.getId(), 1, new BigDecimal("60.00")),
                new ContentItemRequest(open.getId(), 2, new BigDecimal("40.00")))));
        entityManager.flush();
        entityManager.clear();

        assertEquals(CorrectionMode.DEFERRED, composed.correction());
        assertEquals(CorrectionMode.DEFERRED, contentRepository.findById(composed.contentId()).orElseThrow().getCorrection());
    }

    /**
     * HU13 - El mismo banco, sin la abierta: las autocorregibles solas siguen
     * siendo IMMEDIATE, aunque el profesor tenga abiertas en su banco.
     */
    @Test
    @DisplayName("HU13: sin la respuesta abierta, el mismo banco se compone IMMEDIATE")
    void withoutTheOpenAnswerTheContentIsComposedImmediate() {
        ownOpenQuestion(TEACHER, "Explica la inversion de dependencias");

        ComposedContentResponse composed = composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(CHALLENGE, List.of(
                new ContentItemRequest(first.getId(), 1, new BigDecimal("60.00")),
                new ContentItemRequest(second.getId(), 2, new BigDecimal("40.00")))));

        assertEquals(CorrectionMode.IMMEDIATE, composed.correction());
    }

    /**
     * HU13 - Un contenido de una sola pregunta abierta tambien es DEFERRED: no hace
     * falta mezclarla con autocorregibles.
     */
    @Test
    @DisplayName("HU13: un contenido de solo respuestas abiertas se compone DEFERRED")
    void aContentWithOnlyOpenAnswersIsComposedDeferred() {
        ItemVersionEntity open = ownOpenQuestion(TEACHER, "Explica la inversion de dependencias");

        ComposedContentResponse composed = composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(CHALLENGE, List.of(
                new ContentItemRequest(open.getId(), 1, new BigDecimal("100.00")))));

        assertEquals(CorrectionMode.DEFERRED, composed.correction());
    }

    /** HU71: las dos escalas aceptadas se guardan tal como se eligieron. */
    @ParameterizedTest(name = "escala {0}")
    @ValueSource(ints = {10, 100})
    @DisplayName("HU71: las escalas 10 y 100 se aceptan y se guardan")
    void aSupportedGradeScaleIsStored(final int scale) {
        ComposedContentResponse composed = composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(CHALLENGE, List.of(
                new ContentItemRequest(first.getId(), 1, new BigDecimal("100.00"))), scale));

        assertEquals(scale, contentRepository.findById(composed.contentId()).orElseThrow().getGradeScale());
    }

    /** HU71: un pedido sin escala queda en 100, la escala que tenian todos los contenidos. */
    @Test
    @DisplayName("HU71: sin escala el contenido queda en 100")
    void aContentWithoutGradeScaleGetsAHundred() {
        ComposedContentResponse composed = composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(CHALLENGE, List.of(
                new ContentItemRequest(first.getId(), 1, new BigDecimal("100.00")))));

        assertEquals(100, contentRepository.findById(composed.contentId()).orElseThrow().getGradeScale());
    }

    /**
     * HU71: recomponer un desafio crea un contenido nuevo (HU14), y cada uno conserva
     * la escala con la que se compuso.
     */
    @Test
    @DisplayName("HU71: recomponer el desafio con otra escala no cambia la del contenido anterior")
    void recomposingWithAnotherScaleKeepsEachContentsOwnScale() {
        ComposedContentResponse before = composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(CHALLENGE, List.of(
                new ContentItemRequest(first.getId(), 1, new BigDecimal("100.00"))), 100));
        ComposedContentResponse after = composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(CHALLENGE, List.of(
                new ContentItemRequest(first.getId(), 1, new BigDecimal("100.00"))), 10));
        entityManager.flush();
        entityManager.clear();

        assertEquals(100, contentRepository.findById(before.contentId()).orElseThrow().getGradeScale());
        assertEquals(10, contentRepository.findById(after.contentId()).orElseThrow().getGradeScale());
    }

    /** HU78 (#7229): sin modo, el contenido es un cuestionario comun, como todos los anteriores. */
    @Test
    @DisplayName("HU78 CA4: sin quiz_mode el contenido queda STANDARD y sigue aceptando cualquier pregunta")
    void aContentWithoutQuizModeIsStandard() {
        ComposedContentResponse composed = composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(CHALLENGE, List.of(
                new ContentItemRequest(first.getId(), 1, new BigDecimal("100.00")))));

        assertEquals(QuizMode.STANDARD, contentRepository.findById(composed.contentId()).orElseThrow().getQuizMode());
    }

    /** HU78 CA1 (#7229): preguntas que cumplen las reglas se componen en modo mago. */
    @Test
    @DisplayName("HU78 CA1: un cuestionario del mago con preguntas validas queda WIZARD")
    void aWizardQuizWithValidQuestionsIsStoredAsWizard() {
        ItemVersionEntity wizardQuestion = ownWizardQuestion(TEACHER, "Que hace un hechizo de escarcha");

        ComposedContentResponse composed = composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(CHALLENGE, List.of(
                new ContentItemRequest(wizardQuestion.getId(), 1, new BigDecimal("100.00"))), null, "WIZARD"));

        ContentEntity stored = contentRepository.findById(composed.contentId()).orElseThrow();
        assertEquals(QuizMode.WIZARD, stored.getQuizMode());
        assertEquals(CorrectionMode.IMMEDIATE, stored.getCorrection());
    }

    /**
     * HU78 CA3 (#7229): una pregunta que no sirve para el mago frena la composicion antes de
     * reclamar el desafio y de copiar: no queda ni el contenido, ni el reclamo, ni una copia.
     */
    @Test
    @DisplayName("HU78 CA3: una pregunta que no sirve para el mago rechaza con 422 y no persiste nada")
    void aQuestionThatDoesNotFitTheWizardIsRejectedAndNothingIsStored() {
        ItemVersionEntity wizardQuestion = ownWizardQuestion(TEACHER, "Que hace un hechizo de escarcha");
        long itemsBefore = itemRepository.count();

        ResponseStatusException rejected = assertThrows(ResponseStatusException.class,
                () -> composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(CHALLENGE, List.of(
                        new ContentItemRequest(wizardQuestion.getId(), 1, new BigDecimal("50.00")),
                        new ContentItemRequest(first.getId(), 2, new BigDecimal("50.00"))), null, "WIZARD")));

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, rejected.getStatusCode());
        assertEquals("items[1]: content.wizard.min_options; item_version_id: " + first.getId(), rejected.getReason());
        assertEquals(0, contentRepository.count());
        assertEquals(itemsBefore, itemRepository.count());
        assertTrue(owners.findById(CHALLENGE).isEmpty());
    }

    /**
     * HU78 (#7229): un modo que no es ninguno de los del contrato se rechaza con el campo y la
     * clave, como la escala (HU71). Los valores viajan en mayusculas: {@code wizard} no vale.
     *
     * @param mode un modo que no existe
     */
    @ParameterizedTest(name = "quiz_mode {0}")
    @ValueSource(strings = {"MAGO", "wizard", "", " WIZARD"})
    @DisplayName("HU78: un quiz_mode desconocido rechaza con 422 y no persiste nada")
    void anUnknownQuizModeIsRejected(final String mode) {
        ResponseStatusException rejected = assertThrows(ResponseStatusException.class,
                () -> composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(CHALLENGE, List.of(
                        new ContentItemRequest(first.getId(), 1, new BigDecimal("100.00"))), null, mode)));

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, rejected.getStatusCode());
        assertEquals(ContentCompositionRules.INVALID_QUIZ_MODE, rejected.getReason());
        assertEquals(0, contentRepository.count());
    }

    /**
     * HU78 borde: recomponer un desafio crea un contenido nuevo (HU14), y cada uno conserva el
     * modo con el que se compuso, como la escala (HU71).
     */
    @Test
    @DisplayName("HU78 borde: recomponer el desafio con otro modo no cambia el del contenido anterior")
    void recomposingWithAnotherQuizModeKeepsEachContentsOwnMode() {
        ItemVersionEntity wizardQuestion = ownWizardQuestion(TEACHER, "Que hace un hechizo de escarcha");
        ComposedContentResponse before = composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(CHALLENGE, List.of(
                new ContentItemRequest(wizardQuestion.getId(), 1, new BigDecimal("100.00"))), null, "WIZARD"));
        ComposedContentResponse after = composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(CHALLENGE, List.of(
                new ContentItemRequest(wizardQuestion.getId(), 1, new BigDecimal("100.00"))), null, "STANDARD"));
        entityManager.flush();
        entityManager.clear();

        assertEquals(QuizMode.WIZARD, contentRepository.findById(before.contentId()).orElseThrow().getQuizMode());
        assertEquals(QuizMode.STANDARD, contentRepository.findById(after.contentId()).orElseThrow().getQuizMode());
    }

    private ItemVersionEntity ownWizardQuestion(final String authorId, final String statement) {
        Instant now = Instant.now();
        ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, authorId, now);
        item.addVersion(statement, ItemType.MULTIPLE_CHOICE, "{\"options\":[\"a\",\"b\",\"c\",\"d\"]}",
                "{\"correct_index\":3}", now);
        ItemEntity saved = itemRepository.save(item);
        entityManager.flush();
        return saved.getLatestVersion();
    }

    private ItemVersionEntity ownOpenQuestion(final String authorId, final String statement) {
        Instant now = Instant.now();
        ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, authorId, now);
        item.addVersion(statement, ItemType.OPEN_ANSWER, "{\"instructions\":\"Con un ejemplo\"}", "{}", now);
        ItemEntity saved = itemRepository.save(item);
        entityManager.flush();
        return saved.getLatestVersion();
    }

    @Test
    @DisplayName("F-01: componer con cohorte deja el contenido en la cohorte; sin cohorte queda del profesor")
    void compositionOwnsTheContentWithTheCohortOrWithTheTeacher() {
        final UUID author = UUID.randomUUID();
        final UUID cohort = UUID.randomUUID();
        final ItemVersionEntity own = ownQuestion(author.toString(), "Pregunta de la cohorte");
        when(courses.membershipOf(TestOrganizations.PRIMARY, cohort, author)).thenReturn(Optional.of(
                new CohortMembership(cohort, CohortRole.PROFESSOR, true, true)));

        final ComposedContentResponse inCohort = composer.compose(TestOrganizations.PRIMARY, author.toString(),
                new ComposeContentRequest(UUID.randomUUID(),
                        List.of(new ContentItemRequest(own.getId(), 1, new BigDecimal("100.00"))),
                        null, null, null, null, null, cohort, null, null, null));
        final ComposedContentResponse personal = composer.compose(TestOrganizations.PRIMARY, author.toString(),
                new ComposeContentRequest(UUID.randomUUID(),
                        List.of(new ContentItemRequest(own.getId(), 1, new BigDecimal("100.00")))));
        entityManager.flush();
        entityManager.clear();

        final ContentEntity cohortContent = contentRepository.findById(inCohort.contentId()).orElseThrow();
        final ContentEntity personalContent = contentRepository.findById(personal.contentId()).orElseThrow();
        assertEquals(ContentOwnerType.COHORT, cohortContent.getOwnerType());
        assertEquals(cohort, cohortContent.getOwnerId());
        assertEquals(cohort, cohortContent.getCourseCohortId());
        assertEquals(author, cohortContent.getCreatedBy());
        assertEquals(author, cohortContent.getLastEditedBy());
        assertEquals(ContentOwnerType.TEACHER, personalContent.getOwnerType());
        assertEquals(author, personalContent.getOwnerId());
        assertNull(personalContent.getCourseCohortId());
    }

    private ItemVersionEntity ownQuestion(final String authorId, final String statement) {
        Instant now = Instant.now();
        ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, authorId, now);
        item.addVersion(statement, ItemType.MULTIPLE_CHOICE, "{\"options\":[\"a\",\"b\"]}", "{\"correct_index\":0}", now);
        ItemEntity saved = itemRepository.save(item);
        entityManager.flush();
        return saved.getLatestVersion();
    }
}

