package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.CalculatedItemDrawEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.CalculatedDrawResult;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.CalculatedItemDrawRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.TreeSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** HU38 (#3072): el sorteo de cada intento, guardado y nunca vuelto a sortear. */
@ExtendWith(MockitoExtension.class)
class CalculatedDrawServiceTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final Instant NOW = Instant.parse("2026-09-27T10:00:00Z");
    private static final UUID ATTEMPT = UUID.randomUUID();
    private static final long VERSION = 17L;

    private static final JsonNode BASE_AND_HEIGHT = MAPPER.readTree("""
            {"variables": [{"name": "b", "min": 1, "max": 10, "type": "INTEGER"},
                           {"name": "h", "min": 0.5, "max": 2, "type": "DECIMAL"}]}
            """);
    private static final JsonNode AREA = MAPPER.readTree("{\"formula\": \"b * h\", \"tolerance\": 0.01}");

    @Mock
    private CalculatedItemDrawRepository repository;

    private CalculatedDrawServiceImpl service;

    @BeforeEach
    void setUp() {
        final Exp4jFormulaEvaluator evaluator = new Exp4jFormulaEvaluator();
        service = new CalculatedDrawServiceImpl(repository, evaluator, new CalculatedDistractorGeneratorImpl(evaluator),
                MAPPER, Clock.fixed(NOW, ZoneOffset.UTC), new SplittableRandom());
    }

    private CalculatedItemDrawEntity savedDraw() {
        final ArgumentCaptor<CalculatedItemDrawEntity> saved = ArgumentCaptor.forClass(CalculatedItemDrawEntity.class);
        verify(repository).saveAndFlush(saved.capture());
        return saved.getValue();
    }

    @RepeatedTest(20)
    @DisplayName("HU38: cada valor cae dentro de su rango y respeta su tipo (entero sin decimales, decimal con 2)")
    void valuesAreInsideTheRangeAndOfTheirKind() {
        final CalculatedDrawResult draw = service.drawOrGet(ATTEMPT, VERSION, ItemType.CALCULATED, BASE_AND_HEIGHT, AREA);

        final BigDecimal b = draw.variableValues().get("b");
        final BigDecimal h = draw.variableValues().get("h");
        assertThat(b.scale()).isZero();
        assertThat(b).isBetween(BigDecimal.ONE, BigDecimal.TEN);
        assertThat(h.scale()).isEqualTo(2);
        assertThat(h).isBetween(new BigDecimal("0.5"), new BigDecimal("2"));
        assertThat(draw.options()).isNull();
    }

    @Test
    @DisplayName("HU38-CA3: el sorteo se guarda con el intento y la version, con los valores que se devolvieron")
    void theDrawIsSavedWithTheAttempt() {
        final CalculatedDrawResult draw = service.drawOrGet(ATTEMPT, VERSION, ItemType.CALCULATED, BASE_AND_HEIGHT, AREA);

        final CalculatedItemDrawEntity saved = savedDraw();
        assertThat(saved.getDeliveryId()).isEqualTo(ATTEMPT);
        assertThat(saved.getItemVersionId()).isEqualTo(VERSION);
        assertThat(saved.getCreatedAt()).isEqualTo(NOW);
        assertThat(saved.getVariableValues())
                .isEqualTo(MAPPER.writeValueAsString(draw.variableValues()));
        assertThat(saved.getOptions()).isNull();
    }

    @Test
    @DisplayName("HU38-CA3, escenario 3: si ya hay sorteo se devuelve ese y no se sortea de nuevo")
    void anExistingDrawIsNeverRedrawn() {
        when(repository.findByDeliveryIdAndItemVersionId(ATTEMPT, VERSION)).thenReturn(Optional.of(
                CalculatedItemDrawEntity.builder().deliveryId(ATTEMPT).itemVersionId(VERSION)
                        .variableValues("{\"b\": 7, \"h\": 1.25}").createdAt(NOW).build()));

        final CalculatedDrawResult draw = service.drawOrGet(ATTEMPT, VERSION, ItemType.CALCULATED, BASE_AND_HEIGHT, AREA);

        assertThat(draw.variableValues().get("b")).isEqualByComparingTo("7");
        assertThat(draw.variableValues().get("h")).isEqualByComparingTo("1.25");
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU38-CA3: dos intentos distintos dan, en general, sorteos distintos")
    void differentAttemptsGetDifferentDraws() {
        final Set<String> draws = new HashSet<>();
        for (int i = 0; i < 20; i++) {
            draws.add(service.drawOrGet(UUID.randomUUID(), VERSION, ItemType.CALCULATED, BASE_AND_HEIGHT, AREA)
                    .variableValues().toString());
        }
        assertThat(draws).hasSizeGreaterThan(1);
    }

    @Test
    @DisplayName("HU38-CA4: la opcion multiple guarda sus opciones mezcladas, distintas y con la correcta")
    void aMultipleChoiceSavesItsOptions() {
        final JsonNode criterion = MAPPER.readTree("{\"formula\": \"b * h\", \"distractor_count\": 3}");

        final CalculatedDrawResult draw = service.drawOrGet(ATTEMPT, VERSION, ItemType.CALCULATED_MULTIPLE_CHOICE,
                BASE_AND_HEIGHT, criterion);

        final BigDecimal correct = draw.variableValues().get("b").multiply(draw.variableValues().get("h"));
        assertThat(draw.options()).hasSize(4);
        assertThat(new TreeSet<>(draw.options())).hasSize(4);
        assertThat(draw.options()).anySatisfy(option -> assertThat(option).isEqualByComparingTo(correct));
        assertThat(savedDraw().getOptions()).isEqualTo(MAPPER.writeValueAsString(draw.options()));
    }

    @Test
    @DisplayName("HU38: si otra lectura sorteo primero (UNIQUE), se devuelve el sorteo ganador y no un 500")
    void aConcurrentDrawReturnsTheWinner() {
        final CalculatedItemDrawEntity winner = CalculatedItemDrawEntity.builder().deliveryId(ATTEMPT)
                .itemVersionId(VERSION).variableValues("{\"b\": 3, \"h\": 2.00}").createdAt(NOW).build();
        when(repository.findByDeliveryIdAndItemVersionId(ATTEMPT, VERSION))
                .thenReturn(Optional.empty(), Optional.of(winner));
        when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("uq_calculated_draw_delivery_item"));

        final CalculatedDrawResult draw = service.drawOrGet(ATTEMPT, VERSION, ItemType.CALCULATED, BASE_AND_HEIGHT, AREA);

        assertThat(draw.variableValues().get("b")).isEqualByComparingTo("3");
    }

    @Test
    @DisplayName("HU38: un sorteo con el que la formula no da un numero se descarta y se vuelve a sortear")
    void aDrawThatIsNotANumberIsRetried() {
        final JsonNode payload = MAPPER.readTree("""
                {"variables": [{"name": "x", "min": 2, "max": 4, "type": "INTEGER"}]}
                """);
        final JsonNode criterion = MAPPER.readTree("{\"formula\": \"1 / (x - 3)\", \"tolerance\": 0}");

        for (int i = 0; i < 20; i++) {
            final CalculatedDrawResult draw = service.drawOrGet(UUID.randomUUID(), VERSION, ItemType.CALCULATED,
                    payload, criterion);
            assertThat(draw.variableValues().get("x")).isNotEqualByComparingTo("3");
        }
    }

    @Test
    @DisplayName("HU38: si ningun sorteo da un numero, falla explicito indicando el itemVersionId y no guarda nada")
    void aFormulaThatNeverGivesANumberFails() {
        final JsonNode payload = MAPPER.readTree("""
                {"variables": [{"name": "x", "min": -5, "max": -1, "type": "INTEGER"}]}
                """);

        assertThatThrownBy(() -> service.drawOrGet(ATTEMPT, VERSION, ItemType.CALCULATED, payload,
                MAPPER.readTree("{\"formula\": \"sqrt(x)\", \"tolerance\": 0}")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("itemVersionId=" + VERSION);
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU38: al abrir el intento se sortean solo las preguntas calculadas del contenido")
    void drawAllOnlyDrawsCalculatedQuestions() {
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "teacher", NOW);
        content.addItem(version(1L, ItemType.TRUE_FALSE, "{}", "{\"correct_value\": true}"), 1, new BigDecimal("50"));
        content.addItem(version(2L, ItemType.CALCULATED, BASE_AND_HEIGHT.toString(), AREA.toString()), 2,
                new BigDecimal("50"));

        service.drawAll(ATTEMPT, content.getItems());

        verify(repository, times(1)).saveAndFlush(any());
        assertThat(savedDraw().getItemVersionId()).isEqualTo(2L);
    }

    private static ItemVersionEntity version(final long id, final ItemType type, final String payload,
                                             final String criterion) {
        final ItemVersionEntity version = new ItemVersionEntity();
        version.setId(id);
        version.setType(type);
        version.setPayload(payload);
        version.setCriterion(criterion);
        return version;
    }
}
