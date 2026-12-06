package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.storefront.OfferConfigurationDto;
import ar.edu.utn.frc.tup.p4.dtos.templates.BaseTemplateDto;
import ar.edu.utn.frc.tup.p4.dtos.templates.TemplateParameterConditionDto;
import ar.edu.utn.frc.tup.p4.dtos.templates.TemplateParameterDto;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.ParameterType;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Mapper building the professor-facing view of a base template: its identity,
 * the parameters each item type lets the professor configure (mirroring the
 * rules of {@code ValidOfferConfigurationValidator}) and a typical configuration
 * built from the template defaults.
 */
@Component
@NoArgsConstructor
public class BaseTemplateMapper {

    /**
     * Key of the boost mode parameter, which other boost parameters depend on.
     */
    private static final String BOOST_MODE = "boostMode";

    /**
     * Maps a base template to its professor-facing DTO.
     *
     * @param template the base template entity
     * @return template DTO with its parameters, or null if template is null
     */
    public BaseTemplateDto toDto(BaseTemplateEntity template) {
        if (template == null) {
            return null;
        }

        return BaseTemplateDto.builder()
                .templateId(template.getTemplateId())
                .itemType(template.getItemType())
                .name(template.getName())
                .description(template.getDescription())
                .icon(template.getIcon())
                .defaultCoinPrice(template.getDefaultCoinPrice())
                .parameters(buildParameters(template.getItemType()))
                .defaultConfiguration(buildDefaultConfiguration(template))
                .build();
    }

    /**
     * Builds the configurable parameters of an item type: the coin price, shared
     * by every type, followed by the parameters that type owns.
     *
     * @param itemType the item category
     * @return ordered list of parameter descriptors
     */
    private List<TemplateParameterDto> buildParameters(ItemType itemType) {
        List<TemplateParameterDto> parameters = new ArrayList<>();
        parameters.add(integerParameter("coinPrice", "Precio en monedas", null));
        if (itemType != null) {
            List<TemplateParameterDto> typeParameters = switch (itemType) {
                case SHIELD -> shieldParameters();
                case BOOST_XP, BOOST_COINS -> boostParameters();
                case LIFE -> List.of(integerParameter("livesGranted", "Vidas que restaura", null));
                case AI_CREDITS -> List.of(integerParameter("creditsQuantity", "Cantidad de créditos de IA", null));
                case ROBOT_SKIN -> List.of();
            };
            parameters.addAll(typeParameters);
        }
        return parameters;
    }

    /**
     * Builds the SHIELD-owned parameters.
     *
     * @return shield parameter descriptors
     */
    private List<TemplateParameterDto> shieldParameters() {
        return List.of(
                integerParameter("charges", "Cargas (intentos fallidos que absorbe)", null),
                enumParameter("applicableChallenges", "Desafíos donde aplica",
                        ChallengeApplicability.values(), null),
                TemplateParameterDto.builder().name("usableInExams")
                        .label("¿Se puede usar en exámenes?").type(ParameterType.BOOLEAN)
                        .required(true).build()
        );
    }

    /**
     * Builds the BOOST_XP/BOOST_COINS-owned parameters, including the
     * TTL/PER_EXAM-specific ones.
     *
     * @return boost parameter descriptors
     */
    private List<TemplateParameterDto> boostParameters() {
        return List.of(
                TemplateParameterDto.builder()
                        .name("multiplier")
                        .label("Multiplicador")
                        .type(ParameterType.DECIMAL)
                        .required(true)
                        .minValue(BaseTemplateEntity.MIN_MULTIPLIER)
                        .build(),
                enumParameter(BOOST_MODE, "Modo de duración (por tiempo o por evaluaciones)",
                        BoostMode.values(), null),
                integerParameter("durationMinutes", "Duración en minutos", whenBoostMode(BoostMode.TTL)),
                integerParameter("attempts", "Evaluaciones cubiertas", whenBoostMode(BoostMode.PER_EXAM)),
                enumParameter("consumptionRule", "Regla de consumo de intentos",
                        ConsumptionRule.values(), whenBoostMode(BoostMode.PER_EXAM))
        );
    }

    /**
     * Builds the typical configuration a professor would start from, taken
     * from the template defaults. The effect summary is left empty: it belongs
     * to a published offer, and the template description already explains the
     * effect in plain language.
     *
     * @param template the base template entity
     * @return configuration DTO built from the template defaults
     */
    private OfferConfigurationDto buildDefaultConfiguration(BaseTemplateEntity template) {
        return OfferConfigurationDto.builder()
                .charges(template.getDefaultCharges())
                .applicableChallenges(template.getDefaultApplicableChallenges())
                .usableInExams(template.isDefaultUsableInExams())
                .multiplier(template.getDefaultMultiplier())
                .boostMode(template.getDefaultBoostMode())
                .durationMinutes(template.getDefaultDurationMinutes())
                .attempts(template.getDefaultAttempts())
                .consumptionRule(template.getDefaultConsumptionRule())
                .livesGranted(template.getDefaultLivesGranted())
                .creditsQuantity(template.getDefaultCreditsQuantity())
                .build();
    }

    /**
     * Builds the condition met when the boost mode holds the given value.
     *
     * @param mode boost mode the parameter depends on
     * @return condition descriptor
     */
    private TemplateParameterConditionDto whenBoostMode(BoostMode mode) {
        return TemplateParameterConditionDto.builder()
                .parameter(BOOST_MODE)
                .value(mode.name())
                .build();
    }

    /**
     * Builds a required whole-number parameter that accepts values from one.
     *
     * @param name parameter key
     * @param label plain-language label
     * @param appliesWhen condition under which it applies, or null if always
     * @return parameter descriptor
     */
    private TemplateParameterDto integerParameter(String name, String label, TemplateParameterConditionDto appliesWhen) {
        return TemplateParameterDto.builder()
                .name(name)
                .label(label)
                .type(ParameterType.INTEGER)
                .required(true)
                .minValue(BigDecimal.ONE)
                .appliesWhen(appliesWhen)
                .build();
    }

    /**
     * Builds a required parameter restricted to the given enum values.
     *
     * @param name parameter key
     * @param label plain-language label
     * @param values accepted enum constants
     * @param appliesWhen condition under which it applies, or null if always
     * @return parameter descriptor
     */
    private TemplateParameterDto enumParameter(String name, String label, Enum<?>[] values,
                                               TemplateParameterConditionDto appliesWhen) {
        return TemplateParameterDto.builder()
                .name(name)
                .label(label)
                .type(ParameterType.ENUM)
                .required(true)
                .allowedValues(Arrays.stream(values).map(Enum::name).toList())
                .appliesWhen(appliesWhen)
                .build();
    }
}
