package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.AttemptDrawnItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentDrawRuleEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.DistributionMode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AttemptDrawnItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptDrawnItemRepository.OriginCount;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Bolsa de preguntas: que preguntas recibe cada intento y como se leen despues.
 */
@ExtendWith(MockitoExtension.class)
class QuestionDrawServiceTest {

    private static final UUID ORGANIZATION = TestOrganizations.PRIMARY;
    private static final UUID ATTEMPT = UUID.fromString("a1b2c3d4-0000-0000-0000-000000000001");
    private static final BigDecimal POINTS = new BigDecimal("20.00");

    @Mock
    private AttemptDrawnItemRepository drawn;

    @Mock
    private ContentRepository contents;

    private QuestionDrawService service;

    @BeforeEach
    void setUp() {
        service = new QuestionDrawService(drawn, contents, new SplittableRandom(7));
    }

    /** Una fija (fila 100) y una bolsa de 4 (filas 101..104) de la que salen 2. */
    private static ContentEntity pooledContent() {
        final ContentEntity content = new ContentEntity(ORGANIZATION, UUID.randomUUID(), "prof-1", Instant.parse("2026-10-01T00:00:00Z"));
        final ContentDrawRuleEntity rule = content.addDrawRule(1, 2);
        rule.setId(1L);
        for (int i = 0; i < 5; i++) {
            final ContentItemEntity item = content.addItem(version(10L + i), i + 1, POINTS);
            item.setId(100L + i);
            if (i > 0) {
                item.setDrawRule(rule);
            }
        }
        return content;
    }

    private static ContentEntity fixedContent() {
        final ContentEntity content = new ContentEntity(ORGANIZATION, UUID.randomUUID(), "prof-1", Instant.parse("2026-10-01T00:00:00Z"));
        content.addItem(version(10L), 1, new BigDecimal("50.00")).setId(100L);
        content.addItem(version(11L), 2, new BigDecimal("50.00")).setId(101L);
        return content;
    }

    private static ItemVersionEntity version(final long id) {
        final ItemVersionEntity version = new ItemVersionEntity();
        version.setId(id);
        version.setType(ItemType.MULTIPLE_CHOICE);
        return version;
    }

    @SuppressWarnings("unchecked")
    private List<AttemptDrawnItemEntity> savedRows() {
        final ArgumentCaptor<List<AttemptDrawnItemEntity>> rows = ArgumentCaptor.forClass(List.class);
        verify(drawn).saveAll(rows.capture());
        return rows.getValue();
    }

    @Test
    @DisplayName("Sin reglas el intento recibe todas las preguntas y no se guarda nada")
    void withoutRules_everyQuestionIsReceivedAndNothingIsSaved() {
        final ContentEntity content = fixedContent();

        assertThat(service.drawFor(ATTEMPT, content)).isEqualTo(content.getItems());
        assertThat(service.questionsOf(ATTEMPT, content)).isEqualTo(content.getItems());
        verify(drawn, never()).saveAll(any());
        verify(contents, never()).lockRulesByMode(any(), any());
    }

    @Test
    @DisplayName("Reparto equitativo: una regla al azar junto a una equitativa no recibe orden por conteo, pero el contenido bloquea")
    void mixedRules_onlyTheBalancedOneIsOrderedByCount() {
        final ContentEntity content = balancedContent(2, 1);
        final ContentDrawRuleEntity random = content.addDrawRule(2, 1, DistributionMode.RANDOM);
        random.setId(2L);
        for (int i = 0; i < 2; i++) {
            final ItemEntity bank = new ItemEntity();
            bank.setId(600L + i);
            final ItemVersionEntity version = version(20L + i);
            version.setItem(bank);
            final ContentItemEntity item = content.addItem(version, 10 + i, POINTS);
            item.setId(300L + i);
            item.setDrawRule(random);
        }
        // 300 ya salio 50 veces: si la regla al azar se ordenara por conteo, nunca la daria.
        when(drawn.countReceivedByOrigin(content.getChallengeId())).thenReturn(List.of(new OriginCount(600L, 50L)));
        final Set<Long> fromRandom = new HashSet<>();

        for (int entry = 0; entry < 30; entry++) {
            service.drawFor(UUID.randomUUID(), content).stream().map(ContentItemEntity::getId)
                    .filter(id -> id >= 300L).forEach(fromRandom::add);
        }

        assertThat(fromRandom).containsExactlyInAnyOrder(300L, 301L);
        verify(contents, atLeastOnce()).lockRulesByMode(content.getId(), DistributionMode.BALANCED);
    }

    @Test
    @DisplayName("Con una regla salen la fija y draw_count distintas de la bolsa, en el orden del contenido, y se guardan")
    void withARule_theFixedAndTheDrawnAreSavedInOrder() {
        final ContentEntity content = pooledContent();

        final List<ContentItemEntity> received = service.drawFor(ATTEMPT, content);

        assertThat(received).hasSize(3).doesNotHaveDuplicates();
        assertThat(received.getFirst().getId()).as("la fija va siempre").isEqualTo(100L);
        assertThat(received).extracting(ContentItemEntity::getOrder).isSorted();
        final List<AttemptDrawnItemEntity> rows = savedRows();
        assertThat(rows).extracting(AttemptDrawnItemEntity::getContentItemId)
                .containsExactlyElementsOf(received.stream().map(ContentItemEntity::getId).toList());
        assertThat(rows).extracting(AttemptDrawnItemEntity::getOrder).containsExactly(1, 2, 3);
        assertThat(rows).extracting(AttemptDrawnItemEntity::getDeliveryId).containsOnly(ATTEMPT);
    }

    @Test
    @DisplayName("El azar reparte la bolsa: con muchos intentos sale cada pregunta")
    void theDrawCoversThePool() {
        final ContentEntity content = pooledContent();
        final Set<Long> seen = new HashSet<>();

        for (int attempt = 0; attempt < 40; attempt++) {
            service.drawFor(UUID.randomUUID(), content).forEach(item -> seen.add(item.getId()));
        }

        assertThat(seen).containsExactlyInAnyOrder(100L, 101L, 102L, 103L, 104L);
    }

    @Test
    @DisplayName("Una regla que quedo con menos preguntas de las que sortea no abre el intento")
    void aRuleWithoutEnoughQuestions_fails() {
        final ContentEntity content = pooledContent();
        content.getItems().subList(2, 5).forEach(item -> item.markDeleted(Instant.parse("2026-10-02T00:00:00Z")));

        assertThatThrownBy(() -> service.drawFor(ATTEMPT, content))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("tiene menos preguntas que las que sortea");
        verify(drawn, never()).saveAll(any());
    }

    @Test
    @DisplayName("Lo recibido se lee del sorteo guardado, en su orden")
    void theReceivedQuestionsComeFromTheSavedDraw() {
        final ContentEntity content = pooledContent();
        when(drawn.findByDeliveryIdAndDeletedAtIsNullOrderByOrderAsc(ATTEMPT)).thenReturn(List.of(
                new AttemptDrawnItemEntity(ATTEMPT, 100L, 1), new AttemptDrawnItemEntity(ATTEMPT, 103L, 2)));

        assertThat(service.questionsOf(ATTEMPT, content)).extracting(ContentItemEntity::getId).containsExactly(100L, 103L);
    }

    @Test
    @DisplayName("Un intento de un contenido con bolsa sin sorteo guardado es un error, no todas las preguntas")
    void aPooledAttemptWithoutDraw_fails() {
        final ContentEntity content = pooledContent();
        when(drawn.findByDeliveryIdAndDeletedAtIsNullOrderByOrderAsc(ATTEMPT)).thenReturn(List.of());

        assertThatThrownBy(() -> service.questionsOf(ATTEMPT, content))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no tiene sorteo");
    }

    @Test
    @DisplayName("Un sorteo que nombra una pregunta de otro contenido es un error")
    void aDrawOfAnotherContent_fails() {
        final ContentEntity content = pooledContent();
        when(drawn.findByDeliveryIdAndDeletedAtIsNullOrderByOrderAsc(ATTEMPT))
                .thenReturn(List.of(new AttemptDrawnItemEntity(ATTEMPT, 999L, 1)));

        assertThatThrownBy(() -> service.questionsOf(ATTEMPT, content))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("pregunta ajena");
    }

    @Test
    @DisplayName("HU16: el cierre de un intento que nunca se abrio sortea ahora; uno abierto usa su sorteo")
    void theClosureDrawsOnlyWhenTheAttemptHasNoDraw() {
        final ContentEntity content = pooledContent();
        when(drawn.findByDeliveryIdAndDeletedAtIsNullOrderByOrderAsc(ATTEMPT)).thenReturn(List.of());

        assertThat(service.questionsForClosure(ATTEMPT, content)).hasSize(3);
        assertThat(savedRows()).hasSize(3);

        final List<AttemptDrawnItemEntity> saved = new ArrayList<>(List.of(new AttemptDrawnItemEntity(ATTEMPT, 101L, 1)));
        final UUID opened = UUID.randomUUID();
        when(drawn.findByDeliveryIdAndDeletedAtIsNullOrderByOrderAsc(opened)).thenReturn(saved);
        assertThat(service.questionsForClosure(opened, content)).extracting(ContentItemEntity::getId).containsExactly(101L);
    }

    /**
     * Reparto equitativo: una regla de {@code size} preguntas de la que salen {@code count}; la pregunta i sale
     * de la pregunta del banco 500 + i y es la fila 200 + i.
     */
    private static ContentEntity balancedContent(final int size, final int count) {
        final ContentEntity content = new ContentEntity(ORGANIZATION, UUID.randomUUID(), "prof-1", Instant.parse("2026-10-01T00:00:00Z"));
        content.setChallengeId(UUID.randomUUID());
        final ContentDrawRuleEntity rule = content.addDrawRule(1, count, DistributionMode.BALANCED);
        rule.setId(1L);
        for (int i = 0; i < size; i++) {
            final ItemEntity bank = new ItemEntity();
            bank.setId(500L + i);
            final ItemVersionEntity version = version(10L + i);
            version.setItem(bank);
            final ContentItemEntity item = content.addItem(version, i + 1, POINTS);
            item.setId(200L + i);
            item.setDrawRule(rule);
        }
        return content;
    }

    /** Lo recibido por pregunta de origen, como lo contaria la base: cada saveAll suma lo que salio. */
    private Map<Long, Long> tallyEachSave(final ContentEntity content) {
        final Map<Long, Long> tally = new HashMap<>();
        final Map<Long, Long> originOfRow = new HashMap<>();
        content.getItems().forEach(item -> originOfRow.put(item.getId(), item.originItemId()));
        when(drawn.countReceivedByOrigin(content.getChallengeId())).thenAnswer(call -> tally.entrySet().stream()
                .map(entry -> new OriginCount(entry.getKey(), entry.getValue())).toList());
        when(drawn.saveAll(any())).thenAnswer(call -> {
            final List<AttemptDrawnItemEntity> rows = call.getArgument(0);
            rows.forEach(row -> tally.merge(originOfRow.get(row.getContentItemId()), 1L, Long::sum));
            return rows;
        });
        return tally;
    }

    @Test
    @DisplayName("Reparto equitativo: con 2 preguntas y 20 entradas sale 10/10, y en ningun momento difieren en mas de 1")
    void balanced_twoQuestionsTwentyEntries_tenAndTen() {
        final ContentEntity content = balancedContent(2, 1);
        final Map<Long, Long> tally = tallyEachSave(content);

        for (int entry = 0; entry < 20; entry++) {
            service.drawFor(UUID.randomUUID(), content);
            final long max = tally.values().stream().mapToLong(Long::longValue).max().orElse(0);
            final long min = tally.size() < 2 ? 0 : tally.values().stream().mapToLong(Long::longValue).min().orElse(0);
            assertThat(max - min).as("diferencia despues de la entrada %d", entry + 1).isLessThanOrEqualTo(1);
        }

        assertThat(tally).containsEntry(500L, 10L).containsEntry(501L, 10L);
    }

    @Test
    @DisplayName("Reparto equitativo: con 3 preguntas, draw_count 2 y 9 entradas cada pregunta sale 6 veces")
    void balanced_drawCountTwo_staysEven() {
        final ContentEntity content = balancedContent(3, 2);
        final Map<Long, Long> tally = tallyEachSave(content);

        for (int entry = 0; entry < 9; entry++) {
            assertThat(service.drawFor(UUID.randomUUID(), content)).hasSize(2).doesNotHaveDuplicates();
        }

        assertThat(tally).containsOnly(Map.entry(500L, 6L), Map.entry(501L, 6L), Map.entry(502L, 6L));
    }

    @Test
    @DisplayName("Reparto equitativo: la menos recibida sale primero, sumando el desplazamiento de cada pregunta")
    void balanced_theLeastReceivedWins_withItsOffset() {
        final ContentEntity content = balancedContent(3, 1);
        // 500 y 501 van 20; 502 recibio 25 pero entro con -7 (cuenta 18): es la que sigue.
        content.getItems().get(2).setDistributionOffset(-7);
        when(drawn.countReceivedByOrigin(content.getChallengeId())).thenReturn(List.of(
                new OriginCount(500L, 20L), new OriginCount(501L, 20L), new OriginCount(502L, 25L)));

        assertThat(service.drawFor(ATTEMPT, content)).extracting(ContentItemEntity::getId).containsExactly(202L);
    }

    @Test
    @DisplayName("Reparto equitativo: los empates se resuelven al azar, no siempre gana la misma")
    void balanced_tiesAreRandom() {
        final ContentEntity content = balancedContent(3, 1);
        when(drawn.countReceivedByOrigin(content.getChallengeId())).thenReturn(List.of());
        final Set<Long> first = new HashSet<>();

        for (int entry = 0; entry < 30; entry++) {
            first.add(service.drawFor(UUID.randomUUID(), content).getFirst().getId());
        }

        assertThat(first).containsExactlyInAnyOrder(200L, 201L, 202L);
    }

    @Test
    @DisplayName("Reparto equitativo: solo una regla equitativa bloquea sus reglas antes de contar")
    void balanced_locksItsRulesBeforeCounting() {
        final ContentEntity content = balancedContent(2, 1);
        when(drawn.countReceivedByOrigin(content.getChallengeId())).thenReturn(List.of());

        service.drawFor(ATTEMPT, content);

        final InOrder order = inOrder(contents, drawn);
        order.verify(contents).lockRulesByMode(content.getId(), DistributionMode.BALANCED);
        order.verify(drawn).countReceivedByOrigin(content.getChallengeId());
    }

    @Test
    @DisplayName("Reparto equitativo: una regla al azar no bloquea ni cuenta, como antes")
    void random_neitherLocksNorCounts() {
        service.drawFor(ATTEMPT, pooledContent());

        verify(contents, never()).lockRulesByMode(any(), any());
        verify(drawn, never()).countReceivedByOrigin(any());
    }

    /**
     * Una regla con una pregunta por tipo dado: la i sale de la pregunta del banco 500 + i, es la fila 200 + i
     * y su version tiene ese tipo.
     */
    private static ContentEntity typedContent(final DistributionMode mode, final int count, final ItemType... types) {
        final ContentEntity content = new ContentEntity(ORGANIZATION, UUID.randomUUID(), "prof-1", Instant.parse("2026-10-01T00:00:00Z"));
        content.setChallengeId(UUID.randomUUID());
        final ContentDrawRuleEntity rule = content.addDrawRule(1, count, mode);
        rule.setId(1L);
        for (int i = 0; i < types.length; i++) {
            final ItemEntity bank = new ItemEntity();
            bank.setId(500L + i);
            final ItemVersionEntity version = version(10L + i);
            version.setItem(bank);
            version.setType(types[i]);
            final ContentItemEntity item = content.addItem(version, i + 1, POINTS);
            item.setId(200L + i);
            item.setDrawRule(rule);
        }
        return content;
    }

    private static boolean isOpen(final ContentItemEntity item) {
        return item.getItemVersion().getType().needsTeacherReview();
    }

    @Test
    @DisplayName("Abiertas: con una sola abierta en la regla, todos los intentos la reciben")
    void oneOpen_isAlwaysDrawn() {
        final ContentEntity content = typedContent(DistributionMode.RANDOM, 2, ItemType.MULTIPLE_CHOICE,
                ItemType.MULTIPLE_CHOICE, ItemType.OPEN_ANSWER, ItemType.TRUE_FALSE);

        for (long seed = 0; seed < 60; seed++) {
            final QuestionDrawService seeded = new QuestionDrawService(drawn, contents, new SplittableRandom(seed));
            final List<ContentItemEntity> received = seeded.drawFor(UUID.randomUUID(), content);
            assertThat(received).as("semilla %d", seed).hasSize(2).doesNotHaveDuplicates()
                    .extracting(ContentItemEntity::getId).contains(202L);
        }
    }

    @Test
    @DisplayName("Abiertas: con 3 abiertas cada intento recibe al menos una y a veces salen varias")
    void severalOpen_atLeastOneAlways_andSometimesMore() {
        final ContentEntity content = typedContent(DistributionMode.RANDOM, 2, ItemType.OPEN_ANSWER,
                ItemType.OPEN_ANSWER, ItemType.OPEN_ANSWER, ItemType.MULTIPLE_CHOICE, ItemType.TRUE_FALSE);
        boolean twoOpen = false;
        final Set<Long> opens = new HashSet<>();

        for (long seed = 0; seed < 80; seed++) {
            final QuestionDrawService seeded = new QuestionDrawService(drawn, contents, new SplittableRandom(seed));
            final List<ContentItemEntity> received = seeded.drawFor(UUID.randomUUID(), content);
            final long openCount = received.stream().filter(QuestionDrawServiceTest::isOpen).count();
            assertThat(received).as("semilla %d", seed).hasSize(2).doesNotHaveDuplicates();
            assertThat(openCount).as("semilla %d", seed).isGreaterThanOrEqualTo(1);
            twoOpen |= openCount == 2;
            received.stream().filter(QuestionDrawServiceTest::isOpen).forEach(item -> opens.add(item.getId()));
        }

        assertThat(twoOpen).as("en alguna semilla salen dos abiertas").isTrue();
        assertThat(opens).as("las tres abiertas pueden salir").containsExactlyInAnyOrder(200L, 201L, 202L);
    }

    @Test
    @DisplayName("Abiertas: draw_count 1 con abiertas entrega una abierta, nunca una cerrada")
    void drawCountOne_withOpen_deliversAnOpen() {
        final ContentEntity content = typedContent(DistributionMode.RANDOM, 1, ItemType.MULTIPLE_CHOICE,
                ItemType.OPEN_ANSWER, ItemType.NUMERIC, ItemType.OPEN_ANSWER);

        for (long seed = 0; seed < 60; seed++) {
            final QuestionDrawService seeded = new QuestionDrawService(drawn, contents, new SplittableRandom(seed));
            final List<ContentItemEntity> received = seeded.drawFor(UUID.randomUUID(), content);
            assertThat(received).as("semilla %d", seed).hasSize(1).allMatch(QuestionDrawServiceTest::isOpen);
        }
    }

    @Test
    @DisplayName("Abiertas: las fijas no cuentan, la garantia es de la regla")
    void aFixedOpenDoesNotSatisfyTheRule() {
        final ContentEntity content = typedContent(DistributionMode.RANDOM, 1, ItemType.MULTIPLE_CHOICE,
                ItemType.OPEN_ANSWER);
        final ItemVersionEntity fixedVersion = version(99L);
        fixedVersion.setType(ItemType.OPEN_ANSWER);
        content.addItem(fixedVersion, 3, POINTS).setId(300L);

        for (long seed = 0; seed < 30; seed++) {
            final QuestionDrawService seeded = new QuestionDrawService(drawn, contents, new SplittableRandom(seed));
            assertThat(seeded.drawFor(UUID.randomUUID(), content)).extracting(ContentItemEntity::getId)
                    .containsExactly(201L, 300L);
        }
    }

    @Test
    @DisplayName("Abiertas: sin abiertas en la regla el resultado es el de siempre con la misma semilla")
    void withoutOpen_theResultIsTheSameAsBefore() {
        final ContentEntity content = typedContent(DistributionMode.RANDOM, 3, ItemType.MULTIPLE_CHOICE,
                ItemType.TRUE_FALSE, ItemType.NUMERIC, ItemType.SHORT_ANSWER, ItemType.MATCHING);

        for (long seed = 0; seed < 30; seed++) {
            final List<ContentItemEntity> expected = new ArrayList<>(content.getItems());
            Collections.shuffle(expected, new SplittableRandom(seed));
            final List<Long> expectedIds = expected.subList(0, 3).stream()
                    .sorted(Comparator.comparing(ContentItemEntity::getOrder))
                    .map(ContentItemEntity::getId).toList();
            final QuestionDrawService seeded = new QuestionDrawService(drawn, contents, new SplittableRandom(seed));

            assertThat(seeded.drawFor(UUID.randomUUID(), content)).as("semilla %d", seed)
                    .extracting(ContentItemEntity::getId).containsExactlyElementsOf(expectedIds);
        }
    }

    @Test
    @DisplayName("Abiertas: en una regla equitativa la abierta garantizada es la menos recibida entre las abiertas")
    void balanced_theGuaranteedOpenIsTheLeastReceivedOpen() {
        final ContentEntity content = typedContent(DistributionMode.BALANCED, 2, ItemType.OPEN_ANSWER,
                ItemType.OPEN_ANSWER, ItemType.MULTIPLE_CHOICE, ItemType.TRUE_FALSE);
        // La abierta 500 salio 5 veces y la 501 una; las cerradas 502 y 503 nunca.
        when(drawn.countReceivedByOrigin(content.getChallengeId())).thenReturn(List.of(
                new OriginCount(500L, 5L), new OriginCount(501L, 1L)));

        for (long seed = 0; seed < 40; seed++) {
            final QuestionDrawService seeded = new QuestionDrawService(drawn, contents, new SplittableRandom(seed));
            assertThat(seeded.drawFor(UUID.randomUUID(), content)).as("semilla %d", seed)
                    .extracting(ContentItemEntity::getId).contains(201L).doesNotContain(200L);
        }
    }

    @Test
    @DisplayName("La vista del alumno recibe las versiones sorteadas, o vacio si el contenido no tiene bolsa")
    void theDrawnVersionsForTheStudentView() {
        final ContentEntity pooled = pooledContent();
        final ContentEntity fixed = fixedContent();
        when(contents.findById(pooled.getId())).thenReturn(Optional.of(pooled));
        when(contents.findById(fixed.getId())).thenReturn(Optional.of(fixed));
        when(drawn.findByDeliveryIdAndDeletedAtIsNullOrderByOrderAsc(ATTEMPT)).thenReturn(List.of(
                new AttemptDrawnItemEntity(ATTEMPT, 100L, 1), new AttemptDrawnItemEntity(ATTEMPT, 104L, 2)));

        assertThat(service.drawnVersionIds(ATTEMPT, pooled.getId())).contains(List.of(10L, 14L));
        assertThat(service.drawnVersionIds(ATTEMPT, fixed.getId())).isEmpty();
    }
}
