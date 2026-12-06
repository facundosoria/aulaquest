package ar.edu.utn.frc.tup.p4.validation;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.configs.ItemLimits;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import ar.edu.utn.frc.tup.p4.validation.impl.ItemPayloadNormalizer;
import ar.edu.utn.frc.tup.p4.validation.impl.KeyCollisions;
import ar.edu.utn.frc.tup.p4.validation.impl.OptionIdsValidator;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Despacha la validacion de {@link ItemPayloadConsistent} al
 * {@link PayloadValidator} del {@link ItemType} declarado en el request
 * (HU12).
 *
 * <p>Los {@code PayloadValidator} son beans de Spring que esta clase recibe
 * todos juntos: sumar un tipo nuevo no le agrega ninguna linea a este
 * archivo, solo un {@code PayloadValidator} nuevo bajo {@code validation.impl}
 * (ver Javadoc de {@link PayloadValidator}).</p>
 */
@Component
public class ItemPayloadConsistentValidator implements ConstraintValidator<ItemPayloadConsistent, ItemRequestDto> {

    /** API-01: limite compartido por alta y edicion. */
    private final ItemLimits limits;

    /** Un validador por tipo, indexado para el despacho. */
    private final Map<ItemType, PayloadValidator> validatorsByType;

    /**
     * Arma el mapa de despacho y falla temprano si a algun {@link ItemType} le
     * falta su {@link PayloadValidator}.
     *
     * @param itemLimits limites de entrada
     * @param validators todos los {@link PayloadValidator} que Spring conoce
     * @throws IllegalStateException si algun {@link ItemType} no tiene validador registrado
     */
    @Autowired
    public ItemPayloadConsistentValidator(final List<PayloadValidator> validators, final ItemLimits itemLimits) {
        this(validators, true, itemLimits);
    }

    /**
     * Constructor de test: permite armar el validador con un subconjunto de
     * tipos, sin la garantia de completitud.
     *
     * <p>Visibilidad de paquete a proposito: no es API de produccion. La
     * garantia de completitud ya la ejercita cualquier {@code @SpringBootTest}
     * real (ver {@code ItemControllerTest}), asi que un test de comportamiento
     * de un solo tipo no necesita conocer a los otros siete para instanciar
     * esta clase.</p>
     *
     * @param itemLimits limites de entrada
     * @param validators      los {@link PayloadValidator} que le interesan al test
     * @param requireComplete si {@code true}, falla si falta algun {@link ItemType}
     * @throws IllegalStateException si {@code requireComplete} es {@code true} y falta algun tipo
     */
    ItemPayloadConsistentValidator(final List<PayloadValidator> validators, final boolean requireComplete, final ItemLimits itemLimits) {
        this.limits = itemLimits;
        this.validatorsByType = validators.stream()
                .collect(Collectors.toMap(PayloadValidator::supportedType, Function.identity()));
        if (requireComplete) {
            final Set<ItemType> missing = EnumSet.allOf(ItemType.class);
            missing.removeAll(validatorsByType.keySet());
            if (!missing.isEmpty()) {
                throw new IllegalStateException("Falta un PayloadValidator para: " + missing);
            }
        }
    }

    /**
     * Valida el par payload/criterion del request contra su propio tipo.
     *
     * <p>Que el {@code criterion} sea obligatorio lo decide aca el tipo y no un
     * {@code @NotNull} del campo: la respuesta abierta es el unico tipo que lo
     * acepta ausente (HU13, CA3), y un {@code "criterion": null} explicito cuenta
     * igual que no mandarlo.</p>
     *
     * @param request request a validar; si {@code type} o {@code payload} son
     *                {@code null} no hace nada, porque eso ya lo cubre el
     *                {@code @NotNull} de cada campo
     * @param context contexto para reportar las violaciones encontradas
     * @return {@code true} si es consistente o si falta algun dato que valida otra anotacion
     */
    @Override
    public boolean isValid(final ItemRequestDto request, final ConstraintValidatorContext context) {
        if (request.getType() == null || request.getPayload() == null) {
            return true;
        }

        final List<PayloadViolation> sizeViolations = new ArrayList<>();
        // En code points, como @CodePointLength en el resto del proyecto: un emoji cuenta como un caracter.
        if (request.getStatement() != null && codePoints(request.getStatement()) > limits.maxStatementChars()) {
            sizeViolations.add(new PayloadViolation("statement", "item.statement.too_long"));
        }
        // shortcut: vuelve a serializar el JSON ya parseado (lineal en su tamano); el techo del cuerpo
        // HTTP lo pone el gateway. Si hiciera falta cortarlo antes del parseo, ir a un limite de request.
        final long jsonChars = (long) codePoints(request.getPayload().toString())
                + (request.getCriterion() == null ? 0 : codePoints(request.getCriterion().toString()));
        if (jsonChars > limits.maxJsonChars()) {
            sizeViolations.add(new PayloadViolation("payload", "item.payload_and_criterion.too_large"));
        }
        if (!sizeViolations.isEmpty()) {
            context.disableDefaultConstraintViolation();
            sizeViolations.forEach(violation -> report(context, violation));
            return false;
        }

        final PayloadValidator validator = validatorsByType.get(request.getType());
        final JsonNode criterion = request.getCriterion();
        final boolean criterionAbsent = criterion == null || criterion.isNull();
        if (criterionAbsent && validator.criterionRequired()) {
            context.disableDefaultConstraintViolation();
            report(context, new PayloadViolation("criterion", "item.criterion.required"));
            return false;
        }

        final List<PayloadViolation> collisions = collisions(request.getPayload(), criterionAbsent ? null : criterion);
        if (!collisions.isEmpty()) {
            context.disableDefaultConstraintViolation();
            collisions.forEach(violation -> report(context, violation));
            return false;
        }

        // HU48: se valida lo mismo que se va a guardar. Sin choques, normalizar no pierde nada, y una
        // grafia rara ("option__ids") queda validada igual que la que guarda ItemPayloadNormalizer.
        final JsonNode payload = ItemPayloadNormalizer.normalize(request.getPayload());
        final List<PayloadViolation> violations = new ArrayList<>(validator.validate(payload,
                criterionAbsent ? null : ItemPayloadNormalizer.normalize(criterion)));
        // HU48 (FIX-5): los ids de opcion son iguales para todos los tipos que los tienen.
        violations.addAll(OptionIdsValidator.validate(request.getType(), payload));
        if (violations.isEmpty()) {
            return true;
        }

        context.disableDefaultConstraintViolation();
        violations.forEach(violation -> report(context, violation));
        return false;
    }

    /**
     * HU48: una clave que llega dos veces, en camelCase y en snake_case, se rechaza antes de
     * validar. Si no, se validaria una y se guardaria la otra ({@link KeyCollisions}).
     *
     * @param payload   el payload tal como llego
     * @param criterion el criterio tal como llego, o {@code null}
     * @return una violacion por cada parte con claves que chocan
     */
    private static List<PayloadViolation> collisions(final JsonNode payload, final JsonNode criterion) {
        final List<PayloadViolation> violations = new ArrayList<>();
        if (KeyCollisions.present(payload)) {
            violations.add(new PayloadViolation("payload", "item.payload.colliding_keys"));
        }
        if (KeyCollisions.present(criterion)) {
            violations.add(new PayloadViolation("criterion", "item.criterion.colliding_keys"));
        }
        return violations;
    }

    /**
     * Agrega una violacion de Bean Validation en el campo exacto que indica el problema.
     *
     * @param context   contexto de la validacion en curso
     * @param violation el campo y la clave i18n a reportar
     */
    private void report(final ConstraintValidatorContext context, final PayloadViolation violation) {
        final String[] segments = violation.field().split("\\.");
        ConstraintValidatorContext.ConstraintViolationBuilder.NodeBuilderCustomizableContext node =
                context.buildConstraintViolationWithTemplate(violation.messageKey()).addPropertyNode(segments[0]);
        for (int i = 1; i < segments.length; i++) {
            node = node.addPropertyNode(segments[i]);
        }
        node.addConstraintViolation();
    }

    private static int codePoints(final String text) {
        return text.codePointCount(0, text.length());
    }
}
