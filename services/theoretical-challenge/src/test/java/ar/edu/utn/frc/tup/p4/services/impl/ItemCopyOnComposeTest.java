package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.ItemBankQuery;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemSummaryResponse;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemUsageResponse;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemAuditEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.ItemCategoryFilter;
import ar.edu.utn.frc.tup.p4.models.AuditOperation;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemAuditRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import ar.edu.utn.frc.tup.p4.services.ItemService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU50 - CI-72: cada pregunta fija se copia al componer y el contenido apunta a la
 * copia, asi que arreglarla en una comision no mueve las notas de otra.
 */
@SpringBootTest
@Transactional
class ItemCopyOnComposeTest {

    /** HU111: el curso del banco en el que se cargan las preguntas del test. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");
    private static final String TEACHER = "teacher-hu50";
    private static final String ANOTHER_TEACHER = "another-teacher-hu50";
    private static final String STATEMENT = "Java compila a bytecode";
    private static final String CRITERION = "{\"correct_value\":true}";

    @Autowired
    private ContentComposer composer;

    @Autowired
    private ItemService itemService;

    @Autowired
    private ItemRepository itemRepository;

    @Autowired
    private ContentRepository contentRepository;

    @Autowired
    private ItemAuditRepository auditRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private ObjectMapper mapper;

    private ItemVersionEntity bank;

    @BeforeEach
    void aQuestionInTheBank() {
        bank = bankQuestion(TEACHER, STATEMENT, CRITERION);
    }

    @Test
    @DisplayName("HU50 CA1 (CI-72): componer dos contenidos con la misma pregunta del banco crea dos copias distintas")
    void ca1TwoContentsWithTheSameQuestionGetTwoDistinctCopies() {
        final ItemVersionEntity inA = composedVersionOf(compose(TEACHER, UUID.randomUUID(), bank.getId()));
        final ItemVersionEntity inB = composedVersionOf(compose(TEACHER, UUID.randomUUID(), bank.getId()));

        assertThat(inA.getId()).isNotEqualTo(inB.getId());
        assertThat(inA.getItem().getId()).isNotEqualTo(inB.getItem().getId());
        assertThat(List.of(inA.getId(), inB.getId())).as("ningun contenido apunta al banco")
                .doesNotContain(bank.getId());
        assertThat(List.of(inA.getItem().getId(), inB.getItem().getId())).doesNotContain(bank.getItem().getId());
    }

    @Test
    @DisplayName("HU50 CA3 (CI-72): la copia guarda su pregunta de origen, la version copiada y es del profesor que compuso")
    void ca3TheCopyKeepsItsOriginAndTheCopiedVersion() {
        final ItemVersionEntity copy = composedVersionOf(compose(TEACHER, UUID.randomUUID(), bank.getId()));
        final ItemEntity copyItem = copy.getItem();

        assertThat(copyItem.isCopy()).isTrue();
        assertThat(copyItem.getSourceItemId()).isEqualTo(bank.getItem().getId());
        assertThat(copyItem.getSourceItemVersionId()).isEqualTo(bank.getId());
        assertThat(copyItem.getAuthorId()).as("Seguridad: la copia es del profesor que compuso").isEqualTo(TEACHER);
        assertThat(copyItem.getVersions()).hasSize(1);
        assertThat(copy.getVersionNumber()).isEqualTo(1);
        assertThat(copy.getStatement()).isEqualTo(bank.getStatement());
        assertThat(copy.getType()).isEqualTo(bank.getType());
        assertThat(mapper.readTree(copy.getPayload())).isEqualTo(mapper.readTree(bank.getPayload()));
        assertThat(mapper.readTree(copy.getCriterion())).isEqualTo(mapper.readTree(bank.getCriterion()));
    }

    @Test
    @DisplayName("HU50 CA3 (CI-72): se copia la version elegida al componer, aunque el banco ya tenga una mas nueva")
    void ca3TheChosenVersionIsTheOneCopied() {
        final ItemEntity item = bank.getItem();
        item.addVersion("Java compila a codigo nativo", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":false}",
                Instant.now());
        itemRepository.saveAndFlush(item);

        final ItemVersionEntity copy = composedVersionOf(compose(TEACHER, UUID.randomUUID(), bank.getId()));

        assertThat(copy.getItem().getSourceItemVersionId()).isEqualTo(bank.getId());
        assertThat(copy.getStatement()).isEqualTo(STATEMENT);
        assertThat(mapper.readTree(copy.getCriterion())).isEqualTo(mapper.readTree(CRITERION));
    }

    @Test
    @DisplayName("HU50 (CI-72): componer a partir de una copia sigue apuntando a la pregunta del banco")
    void composingFromACopyKeepsTheBankQuestionAsOrigin() {
        final ItemVersionEntity first = composedVersionOf(compose(TEACHER, UUID.randomUUID(), bank.getId()));

        final ItemVersionEntity second = composedVersionOf(compose(TEACHER, UUID.randomUUID(), first.getId()));

        assertThat(second.getItem().getSourceItemId()).isEqualTo(bank.getItem().getId());
        assertThat(second.getItem().getSourceItemVersionId()).isEqualTo(first.getId());
        assertThat(second.getId()).isNotEqualTo(first.getId());
    }

    @Test
    @DisplayName("HU50 CA2 y escenario 2 (CI-72): editar la copia de un contenido no cambia la del otro ni la pregunta del banco")
    void ca2EditingOneCopyLeavesTheOtherCopyAndTheBankAlone() {
        final ItemVersionEntity inA = composedVersionOf(compose(TEACHER, UUID.randomUUID(), bank.getId()));
        final UUID contentB = compose(TEACHER, UUID.randomUUID(), bank.getId());
        final ItemVersionEntity inB = composedVersionOf(contentB);

        itemService.updateItem(TestOrganizations.PRIMARY, inA.getItem().getId(), trueFalse(STATEMENT, false), TEACHER);
        entityManager.flush();
        entityManager.clear();

        final ItemEntity bankItem = itemRepository.findById(bank.getItem().getId()).orElseThrow();
        assertThat(bankItem.getVersions()).as("escenario 2: el banco no cambia").hasSize(1);
        assertThat(mapper.readTree(bankItem.getLatestVersion().getCriterion())).isEqualTo(mapper.readTree(CRITERION));

        final ItemVersionEntity stillInB = composedVersionOf(contentB);
        assertThat(stillInB.getId()).as("el contenido B sigue con su copia").isEqualTo(inB.getId());
        assertThat(stillInB.getItem().getVersions()).as("la copia de B no recibio la edicion").hasSize(1);
        assertThat(mapper.readTree(stillInB.getCriterion())).isEqualTo(mapper.readTree(CRITERION));

        final ItemEntity copyOfA = itemRepository.findById(inA.getItem().getId()).orElseThrow();
        assertThat(copyOfA.getVersions()).as("la edicion quedo en la copia de A").hasSize(2);
        assertThat(copyOfA.getSourceItemId()).as("editar no cambia el origen").isEqualTo(bank.getItem().getId());
    }

    @Test
    @DisplayName("HU50 #4819 y #4820 (CI-72): Mi banco no lista las copias y cuenta en cuantos cuestionarios se copio cada pregunta")
    void theBankListsNoCopiesAndCountsTheContentsThatUsedEachQuestion() {
        final ItemVersionEntity unused = bankQuestion(TEACHER, "Que es un puerto", CRITERION);
        compose(TEACHER, UUID.randomUUID(), bank.getId());
        compose(TEACHER, UUID.randomUUID(), bank.getId());

        final List<ItemSummaryResponse> rows = itemService.listItems(TestOrganizations.PRIMARY, TEACHER,
                new ItemBankQuery(null, null, null, ItemCategoryFilter.NONE, null, 0, 50)).content();

        assertThat(rows).extracting(ItemSummaryResponse::itemId)
                .containsExactlyInAnyOrder(bank.getItem().getId(), unused.getItem().getId());
        assertThat(usedInContents(rows, bank)).isEqualTo(2L);
        assertThat(usedInContents(rows, unused)).isZero();
    }

    @Test
    @DisplayName("HU50 #4820 (CI-72): una pregunta copiada en un solo contenido cuenta una vez aunque el contenido tenga dos versiones suyas")
    void twoVersionsOfTheSameQuestionInOneContentCountOnce() {
        final ItemEntity item = bank.getItem();
        item.addVersion("Java compila a codigo nativo", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":false}",
                Instant.now());
        final ItemVersionEntity second = itemRepository.saveAndFlush(item).getLatestVersion();
        composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(UUID.randomUUID(), List.of(
                new ContentItemRequest(bank.getId(), 1, new BigDecimal("50.00")),
                new ContentItemRequest(second.getId(), 2, new BigDecimal("50.00")))));
        entityManager.flush();

        final List<ItemSummaryResponse> rows = itemService.listItems(TestOrganizations.PRIMARY, TEACHER,
                new ItemBankQuery(null, null, null, ItemCategoryFilter.NONE, null, 0, 50)).content();

        assertThat(usedInContents(rows, bank)).isEqualTo(1L);
        assertThat(itemService.listUsages(TestOrganizations.PRIMARY, bank.getItem().getId(), TEACHER)).as("una fila por copia").hasSize(2);
    }

    @Test
    @DisplayName("HU50 #4820 (CI-72): los usos de una pregunta dicen en que contenido esta cada copia, del mas nuevo al mas viejo")
    void theUsagesNameEachContentAndItsCopy() {
        final UUID challengeA = UUID.randomUUID();
        final UUID contentA = compose(TEACHER, challengeA, bank.getId());
        final UUID contentB = compose(TEACHER, UUID.randomUUID(), bank.getId());

        final List<ItemUsageResponse> usages = itemService.listUsages(TestOrganizations.PRIMARY, bank.getItem().getId(), TEACHER);

        assertThat(usages).extracting(ItemUsageResponse::contentId).containsExactlyInAnyOrder(contentA, contentB);
        final ItemUsageResponse usageA = usages.stream().filter(u -> u.contentId().equals(contentA)).findFirst()
                .orElseThrow();
        assertThat(usageA.challengeId()).isEqualTo(challengeA);
        assertThat(usageA.copyItemId()).isEqualTo(composedVersionOf(contentA).getItem().getId());
        assertThat(usageA.copiedVersionId()).isEqualTo(bank.getId());
        assertThat(usageA.composedAt()).isNotNull();
        assertThat(usages.get(0).composedAt()).isAfterOrEqualTo(usages.get(1).composedAt());
    }

    @Test
    @DisplayName("HU50 #4820 (CI-72): recomponer el mismo desafio cuenta un cuestionario y lista solo su contenido vigente")
    void recomposingTheSameChallengeCountsOnceAndListsOnlyTheCurrentContent() {
        final UUID challenge = UUID.randomUUID();
        compose(TEACHER, challenge, bank.getId());
        compose(TEACHER, challenge, bank.getId());
        final UUID current = compose(TEACHER, challenge, bank.getId());

        final List<ItemSummaryResponse> rows = itemService.listItems(TestOrganizations.PRIMARY, TEACHER,
                new ItemBankQuery(null, null, null, ItemCategoryFilter.NONE, null, 0, 50)).content();
        final List<ItemUsageResponse> usages = itemService.listUsages(TestOrganizations.PRIMARY, bank.getItem().getId(), TEACHER);

        assertThat(usedInContents(rows, bank)).as("el motor abre solo el ultimo contenido del desafio").isEqualTo(1L);
        assertThat(usages).extracting(ItemUsageResponse::contentId).containsExactly(current);
    }

    @Test
    @DisplayName("HU50 HU34 (CI-72): el alta de cada copia queda auditada con CREATE, como un alta del banco")
    void eachCopyLeavesItsCreateInTheAudit() {
        final ItemVersionEntity copy = composedVersionOf(compose(TEACHER, UUID.randomUUID(), bank.getId()));

        final List<ItemAuditEntity> audit = auditRepository.findByItemIdOrderByOccurredAtAscIdAsc(
                copy.getItem().getId());

        assertThat(audit).extracting(ItemAuditEntity::getOperation).containsExactly(AuditOperation.CREATE);
        assertThat(audit.getFirst().getAuthorId()).isEqualTo(TEACHER);
    }

    @Test
    @DisplayName("HU50 (CI-72): una copia no se da de baja suelta: 409 y sigue activa en su cuestionario")
    void aCopyCannotBeDeletedOnItsOwn() {
        final ItemVersionEntity copy = composedVersionOf(compose(TEACHER, UUID.randomUUID(), bank.getId()));
        final Long copyId = copy.getItem().getId();

        assertThatThrownBy(() -> itemService.deleteItem(TestOrganizations.PRIMARY, copyId, TEACHER))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        entityManager.flush();
        entityManager.clear();

        assertThat(itemRepository.findById(copyId).orElseThrow().getDeletedAt()).isNull();
        assertThat(auditRepository.findByItemIdOrderByOccurredAtAscIdAsc(copyId))
                .extracting(ItemAuditEntity::getOperation).doesNotContain(AuditOperation.DELETE);
    }

    @Test
    @DisplayName("HU50 #4820 (CI-72): una copia dada de baja no cuenta ni aparece en los usos")
    void aDeletedCopyIsNeitherCountedNorListed() {
        final ItemVersionEntity copy = composedVersionOf(compose(TEACHER, UUID.randomUUID(), bank.getId()));
        final ItemEntity copyItem = itemRepository.findById(copy.getItem().getId()).orElseThrow();
        copyItem.markDeleted(Instant.now());
        itemRepository.saveAndFlush(copyItem);

        final List<ItemSummaryResponse> rows = itemService.listItems(TestOrganizations.PRIMARY, TEACHER,
                new ItemBankQuery(null, null, null, ItemCategoryFilter.NONE, null, 0, 50)).content();

        assertThat(usedInContents(rows, bank)).isZero();
        assertThat(itemService.listUsages(TestOrganizations.PRIMARY, bank.getItem().getId(), TEACHER)).isEmpty();
    }

    @Test
    @DisplayName("HU50 #4820 (CI-72, D8): los usos solo son de preguntas del banco propio: ajena, copia o inexistente dan 404")
    void usagesAreOnlyForOwnBankQuestions() {
        final ItemVersionEntity copy = composedVersionOf(compose(TEACHER, UUID.randomUUID(), bank.getId()));

        assertNotFound(bank.getItem().getId(), ANOTHER_TEACHER);
        assertNotFound(copy.getItem().getId(), TEACHER);
        assertNotFound(999_999L, TEACHER);
        assertThat(itemService.listUsages(TestOrganizations.PRIMARY, bankQuestion(TEACHER, "Sin usar", CRITERION).getItem().getId(), TEACHER))
                .isEmpty();
    }

    @Test
    @DisplayName("HU50 Performance (CI-72): las 30 preguntas de una composicion se copian en la misma transaccion")
    void thirtyQuestionsAreCopiedInOneComposition() {
        final List<ContentItemRequest> items = new ArrayList<>();
        for (int i = 1; i <= 30; i++) {
            final BigDecimal points = i == 30 ? new BigDecimal("4.30") : new BigDecimal("3.30");
            items.add(new ContentItemRequest(bankQuestion(TEACHER, "Pregunta " + i, CRITERION).getId(), i, points));
        }
        final long itemsBefore = itemRepository.count();

        final UUID contentId = composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(UUID.randomUUID(), items))
                .contentId();
        entityManager.flush();
        entityManager.clear();

        final ContentEntity content = contentRepository.findById(contentId).orElseThrow();
        assertThat(itemRepository.count()).isEqualTo(itemsBefore + 30);
        assertThat(content.getItems()).allSatisfy(ci -> assertThat(ci.getItemVersion().getItem().isCopy()).isTrue());
    }

    private void assertNotFound(final Long itemId, final String authorId) {
        assertThatThrownBy(() -> itemService.listUsages(TestOrganizations.PRIMARY, itemId, authorId))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    private static Long usedInContents(final List<ItemSummaryResponse> rows, final ItemVersionEntity version) {
        return rows.stream().filter(row -> row.itemId().equals(version.getItem().getId())).findFirst()
                .orElseThrow().usedInContents();
    }

    private UUID compose(final String teacher, final UUID challengeId, final Long versionId) {
        final UUID contentId = composer.compose(TestOrganizations.PRIMARY, teacher, new ComposeContentRequest(challengeId,
                List.of(new ContentItemRequest(versionId, 1, new BigDecimal("100.00"))))).contentId();
        entityManager.flush();
        return contentId;
    }

    /** La unica version que usa un contenido de una sola pregunta. */
    private ItemVersionEntity composedVersionOf(final UUID contentId) {
        return contentRepository.findById(contentId).orElseThrow().getItems().getFirst().getItemVersion();
    }

    private ItemVersionEntity bankQuestion(final String authorId, final String statement, final String criterion) {
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, authorId, now);
        item.addVersion(statement, ItemType.TRUE_FALSE, "{}", criterion, now);
        final ItemEntity saved = itemRepository.saveAndFlush(item);
        return saved.getLatestVersion();
    }

    private ItemRequestDto trueFalse(final String statement, final boolean correctValue) {
        final ItemRequestDto request = new ItemRequestDto();
        request.setStatement(statement);
        request.setType(ItemType.TRUE_FALSE);
        request.setPayload(mapper.readTree("{}"));
        request.setCriterion(mapper.readTree("{\"correct_value\":" + correctValue + "}"));
        // HU51: la edicion que cambia la clave llega confirmada, como la manda el front; en el alta se ignora.
        request.setRecalculationConfirmed(true);
        return request;
    }
}
