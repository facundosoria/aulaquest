package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.CalculatedItemDrawEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.CalculatedDefinition;
import ar.edu.utn.frc.tup.p4.models.CalculatedDrawResult;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.CalculatedItemDrawRepository;
import ar.edu.utn.frc.tup.p4.services.CalculatedDistractorGenerator;
import ar.edu.utn.frc.tup.p4.services.CalculatedDrawService;
import ar.edu.utn.frc.tup.p4.services.FormulaEvaluator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * Sortea y guarda las variables de las preguntas calculadas de cada intento (HU38, #3072).
 *
 * <p>El azar sale de un {@link SecureRandom} y no de una semilla derivada del intento.
 * El repositorio es publico y el alumno conoce su {@code attemptId}: con una semilla
 * derivable podria recalcular en que posicion quedo la opcion correcta de una opcion
 * multiple sin conocer la formula. La reproducibilidad no sale de la semilla sino de
 * guardar el sorteo.</p>
 *
 * <p>Sin {@code @Transactional} propio a proposito: al abrir el intento corre dentro de
 * esa transaccion, y desde la vista del alumno cada lectura y cada alta son su propia
 * transaccion, asi una carrera en el alta se resuelve releyendo el sorteo ganador.</p>
 */
@Slf4j
@Service
public final class CalculatedDrawServiceImpl implements CalculatedDrawService {

    /** Sorteos que se prueban hasta encontrar uno con el que la formula de un numero. */
    private static final int MAX_DRAW_ATTEMPTS = 50;

    /** Como se leen los valores guardados. */
    private static final TypeReference<Map<String, BigDecimal>> VALUES = new TypeReference<>() { };

    /** Como se leen las opciones guardadas. */
    private static final TypeReference<List<BigDecimal>> OPTIONS = new TypeReference<>() { };

    /** Los sorteos guardados. */
    private final CalculatedItemDrawRepository repository;

    /** Verifica que cada sorteo de un numero. */
    private final FormulaEvaluator evaluator;

    /** Las opciones de una opcion multiple. */
    private final CalculatedDistractorGenerator distractors;

    /** Lee las preguntas y serializa el sorteo. */
    private final JsonMapper mapper;

    /** Reloj reemplazable en tests. */
    private final Clock clock;

    /** La fuente de azar de los sorteos. */
    private final RandomGenerator random;

    /**
     * Crea el servicio con azar no predecible.
     *
     * @param drawRepository los sorteos guardados
     * @param formulaEvaluator el motor de formulas
     * @param generator        el generador de distractores
     * @param jsonMapper       el mapper de la aplicacion
     * @param appClock         el reloj UTC de la aplicacion
     */
    @Autowired
    public CalculatedDrawServiceImpl(final CalculatedItemDrawRepository drawRepository,
                                     final FormulaEvaluator formulaEvaluator,
                                     final CalculatedDistractorGenerator generator,
                                     final JsonMapper jsonMapper, final Clock appClock) {
        this(drawRepository, formulaEvaluator, generator, jsonMapper, appClock, new SecureRandom());
    }

    /**
     * Constructor de test: permite fijar el azar.
     *
     * @param drawRepository   los sorteos guardados
     * @param formulaEvaluator el motor de formulas
     * @param generator        el generador de distractores
     * @param jsonMapper       el mapper de la aplicacion
     * @param appClock         el reloj
     * @param randomSource     la fuente de azar
     */
    CalculatedDrawServiceImpl(final CalculatedItemDrawRepository drawRepository,
                              final FormulaEvaluator formulaEvaluator,
                              final CalculatedDistractorGenerator generator,
                              final JsonMapper jsonMapper, final Clock appClock,
                              final RandomGenerator randomSource) {
        this.repository = drawRepository;
        this.evaluator = formulaEvaluator;
        this.distractors = generator;
        this.mapper = jsonMapper;
        this.clock = appClock;
        this.random = randomSource;
    }

    @Override
    public void drawAll(final UUID deliveryId, final List<ContentItemEntity> questions) {
        for (final ContentItemEntity item : questions) {
            final ItemVersionEntity version = item.getItemVersion();
            if (version.getType().isCalculated()) {
                drawOrGet(deliveryId, version.getId(), version.getType(),
                        mapper.readTree(version.getPayload()), mapper.readTree(version.getCriterion()));
            }
        }
    }

    @Override
    public CalculatedDrawResult drawOrGet(final UUID deliveryId, final Long itemVersionId, final ItemType type,
                                          final JsonNode payload, final JsonNode criterion) {
        return find(deliveryId, itemVersionId)
                .orElseGet(() -> save(deliveryId, itemVersionId, draw(itemVersionId, type, payload, criterion)));
    }

    @Override
    public Optional<CalculatedDrawResult> find(final UUID deliveryId, final Long itemVersionId) {
        return repository.findByDeliveryIdAndItemVersionId(deliveryId, itemVersionId).map(this::toResult);
    }

    /**
     * Sortea hasta que la formula de un numero con los valores sorteados.
     *
     * <p>El alta ya comprobo la formula en los extremos y en una muestra del rango; esto
     * cubre lo que se le escapa, como {@code 1/(x-3)} con {@code x} entero cayendo en 3.</p>
     *
     * @param itemVersionId identificador de la version de la pregunta
     * @param type          el tipo, para saber si lleva opciones
     * @param payload       declara las variables
     * @param criterion     trae la formula
     * @return los valores y, en una opcion multiple, las opciones
     * @throws IllegalStateException si ningun sorteo da un numero
     */
    private CalculatedDrawResult draw(final Long itemVersionId, final ItemType type,
                                      final JsonNode payload, final JsonNode criterion) {
        final CalculatedDefinition definition = CalculatedDefinition.of(payload, criterion);
        for (int attempt = 0; attempt < MAX_DRAW_ATTEMPTS; attempt++) {
            final Map<String, BigDecimal> values = definition.draw(random);
            try {
                evaluator.result(definition.formula(), values);
                final List<BigDecimal> options = type == ItemType.CALCULATED_MULTIPLE_CHOICE
                        ? distractors.options(definition, values, CalculatedDefinition.distractorCountOf(criterion), random)
                        : null;
                return new CalculatedDrawResult(null, null, values, options);
            } catch (IllegalArgumentException notANumber) {
                log.debug("[HU38] Sorteo descartado porque la formula no da un numero: {}", notANumber.getMessage());
            }
        }
        throw new IllegalStateException("No se pudo sortear la pregunta calculada (itemVersionId="
                + itemVersionId + "): la formula no da un numero con ningun sorteo del rango");
    }

    private CalculatedDrawResult save(final UUID deliveryId, final Long itemVersionId, final CalculatedDrawResult drawn) {
        final CalculatedItemDrawEntity entity = CalculatedItemDrawEntity.builder()
                .deliveryId(deliveryId)
                .itemVersionId(itemVersionId)
                .variableValues(mapper.writeValueAsString(drawn.variableValues()))
                .options(drawn.options() == null ? null : mapper.writeValueAsString(drawn.options()))
                .createdAt(clock.instant())
                .build();
        try {
            repository.saveAndFlush(entity);
        } catch (DataIntegrityViolationException race) {
            // Otro pedido del mismo intento sorteo primero: vale el suyo, que es el que se muestra.
            log.info("[HU38] Sorteo concurrente, se usa el que se guardo primero | deliveryId={} itemVersionId={}",
                    deliveryId, itemVersionId);
            return find(deliveryId, itemVersionId).orElseThrow(() -> race);
        }
        log.debug("[HU38] Sorteo guardado | deliveryId={} itemVersionId={}", deliveryId, itemVersionId);
        return new CalculatedDrawResult(deliveryId, itemVersionId, drawn.variableValues(), drawn.options());
    }

    @SuppressWarnings("PMD.UnusedPrivateMethod")
    private CalculatedDrawResult toResult(final CalculatedItemDrawEntity entity) {
        return new CalculatedDrawResult(entity.getDeliveryId(), entity.getItemVersionId(),
                mapper.readValue(entity.getVariableValues(), VALUES),
                entity.getOptions() == null ? null : mapper.readValue(entity.getOptions(), OPTIONS));
    }
}
