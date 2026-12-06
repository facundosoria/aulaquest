package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.templates.BaseTemplateDto;
import ar.edu.utn.frc.tup.p4.dtos.templates.TemplateParameterConditionDto;
import ar.edu.utn.frc.tup.p4.dtos.templates.TemplateParameterDto;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.ParameterType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link BaseTemplateMapper}: template identity, the configurable
 * parameter descriptors per item type and the typical default configuration.
 */
class BaseTemplateMapperTest {

    private final BaseTemplateMapper mapper = new BaseTemplateMapper();

    @Test
    @DisplayName("toDto: copia identificador, tipo, nombre, descripción, ícono y precio por defecto")
    void toDtoShouldCopyTemplateIdentity() {
        BaseTemplateDto dto = mapper.toDto(shieldTemplate());

        assertThat(dto.getTemplateId()).isEqualTo("tpl-shield-base");
        assertThat(dto.getItemType()).isEqualTo(ItemType.SHIELD);
        assertThat(dto.getName()).isEqualTo("Escudo Base");
        assertThat(dto.getDescription()).isEqualTo("Protege al alumno cuando falla un desafío.");
        assertThat(dto.getIcon()).isEqualTo("shield-rune");
        assertThat(dto.getDefaultCoinPrice()).isEqualTo(350);
    }

    @ParameterizedTest
    @EnumSource(ItemType.class)
    @DisplayName("toDto: el precio en monedas es el primer parámetro de todos los tipos, entero y con mínimo 1")
    void toDtoShouldListCoinPriceFirstForEveryType(ItemType itemType) {
        BaseTemplateEntity template = shieldTemplate();
        template.setItemType(itemType);

        TemplateParameterDto coinPrice = mapper.toDto(template).getParameters().get(0);

        assertThat(coinPrice.getName()).isEqualTo("coinPrice");
        assertThat(coinPrice.getType()).isEqualTo(ParameterType.INTEGER);
        assertThat(coinPrice.isRequired()).isTrue();
        assertThat(coinPrice.getMinValue()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(coinPrice.getAppliesWhen()).isNull();
        assertThat(coinPrice.getLabel()).isNotBlank();
    }

    @Test
    @DisplayName("toDto: SHIELD expone cargas y los desafíos donde aplica con todos sus valores permitidos")
    void toDtoShouldDescribeShieldParameters() {
        List<TemplateParameterDto> parameters = mapper.toDto(shieldTemplate()).getParameters();

        assertThat(parameters).extracting(TemplateParameterDto::getName)
                .containsExactly("coinPrice", "charges", "applicableChallenges", "usableInExams");

        TemplateParameterDto charges = find(parameters, "charges");
        assertThat(charges.getType()).isEqualTo(ParameterType.INTEGER);
        assertThat(charges.getMinValue()).isEqualByComparingTo(BigDecimal.ONE);

        TemplateParameterDto applicability = find(parameters, "applicableChallenges");
        assertThat(applicability.getType()).isEqualTo(ParameterType.ENUM);
        assertThat(applicability.getMinValue()).isNull();
        assertThat(applicability.getAllowedValues())
                .containsExactly("ALL", "THEORETICAL_ONLY", "PRACTICAL_ONLY");

        TemplateParameterDto examEligibility = find(parameters, "usableInExams");
        assertThat(examEligibility.getType()).isEqualTo(ParameterType.BOOLEAN);
        assertThat(examEligibility.isRequired()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = ItemType.class, names = {"BOOST_XP", "BOOST_COINS"})
    @DisplayName("toDto: los boosts exponen multiplicador, modo por tiempo o por intentos y regla de consumo")
    void toDtoShouldDescribeBoostParameters(ItemType itemType) {
        BaseTemplateEntity template = boostXpTemplate();
        template.setItemType(itemType);

        List<TemplateParameterDto> parameters = mapper.toDto(template).getParameters();

        assertThat(parameters).extracting(TemplateParameterDto::getName)
                .containsExactly("coinPrice", "multiplier", "boostMode", "durationMinutes", "attempts", "consumptionRule");

        TemplateParameterDto multiplier = find(parameters, "multiplier");
        assertThat(multiplier.getType()).isEqualTo(ParameterType.DECIMAL);
        assertThat(multiplier.getMinValue()).isEqualByComparingTo(BaseTemplateEntity.MIN_MULTIPLIER);

        TemplateParameterDto boostMode = find(parameters, "boostMode");
        assertThat(boostMode.getType()).isEqualTo(ParameterType.ENUM);
        assertThat(boostMode.getAllowedValues()).containsExactly("TTL", "PER_EXAM");
        assertThat(boostMode.getAppliesWhen()).isNull();

        assertThat(find(parameters, "durationMinutes").getAppliesWhen())
                .isEqualTo(new TemplateParameterConditionDto("boostMode", "TTL"));
        assertThat(find(parameters, "attempts").getAppliesWhen())
                .isEqualTo(new TemplateParameterConditionDto("boostMode", "PER_EXAM"));

        TemplateParameterDto consumptionRule = find(parameters, "consumptionRule");
        assertThat(consumptionRule.getAppliesWhen())
                .isEqualTo(new TemplateParameterConditionDto("boostMode", "PER_EXAM"));
        assertThat(consumptionRule.getAllowedValues()).containsExactly("ALWAYS_CONSUME", "CONSUME_ON_PASS_ONLY");
    }

    @Test
    @DisplayName("toDto: LIFE expone solo las vidas que restaura además del precio")
    void toDtoShouldDescribeLifeParameters() {
        BaseTemplateEntity template = BaseTemplateEntity.builder()
                .templateId("tpl-life-potion")
                .itemType(ItemType.LIFE)
                .name("Poción de Vida Base")
                .defaultCoinPrice(500)
                .defaultLivesGranted(1)
                .build();

        List<TemplateParameterDto> parameters = mapper.toDto(template).getParameters();

        assertThat(parameters).extracting(TemplateParameterDto::getName)
                .containsExactly("coinPrice", "livesGranted");
        assertThat(find(parameters, "livesGranted").getMinValue()).isEqualByComparingTo(BigDecimal.ONE);
    }

    @ParameterizedTest
    @EnumSource(ItemType.class)
    @DisplayName("toDto: solo los parámetros de tipo ENUM informan valores permitidos")
    void toDtoShouldOnlyListAllowedValuesForEnumParameters(ItemType itemType) {
        BaseTemplateEntity template = boostXpTemplate();
        template.setItemType(itemType);

        assertThat(mapper.toDto(template).getParameters()).allSatisfy(parameter -> {
            if (parameter.getType() == ParameterType.ENUM) {
                assertThat(parameter.getAllowedValues()).isNotEmpty();
            } else {
                assertThat(parameter.getAllowedValues()).isNull();
            }
        });
    }

    @Test
    @DisplayName("toDto: la configuración por defecto sirve de ejemplo típico, sin resumen de efecto")
    void toDtoShouldExposeDefaultConfigurationAsTypicalExample() {
        BaseTemplateDto dto = mapper.toDto(boostXpTemplate());

        assertThat(dto.getDefaultCoinPrice()).isEqualTo(400);
        assertThat(dto.getDefaultConfiguration().getMultiplier()).isEqualByComparingTo(new BigDecimal("1.50"));
        assertThat(dto.getDefaultConfiguration().getBoostMode()).isEqualTo(BoostMode.TTL);
        assertThat(dto.getDefaultConfiguration().getDurationMinutes()).isEqualTo(120);
        assertThat(dto.getDefaultConfiguration().getAttempts()).isNull();
        assertThat(dto.getDefaultConfiguration().getEffectSummary()).isNull();
    }

    @Test
    @DisplayName("toDto: la configuración por defecto de SHIELD trae cargas y alcance")
    void toDtoShouldExposeShieldDefaultConfiguration() {
        BaseTemplateDto dto = mapper.toDto(shieldTemplate());

        assertThat(dto.getDefaultConfiguration().getCharges()).isEqualTo(2);
        assertThat(dto.getDefaultConfiguration().getApplicableChallenges())
                .isEqualTo(ChallengeApplicability.PRACTICAL_ONLY);
        assertThat(dto.getDefaultConfiguration().getMultiplier()).isNull();
    }

    @Test
    @DisplayName("toDto: devuelve null si la plantilla es null")
    void toDtoShouldReturnNullForNullTemplate() {
        assertThat(mapper.toDto(null)).isNull();
    }

    private static TemplateParameterDto find(List<TemplateParameterDto> parameters, String name) {
        return parameters.stream()
                .filter(parameter -> parameter.getName().equals(name))
                .findFirst()
                .orElseThrow();
    }

    private static BaseTemplateEntity shieldTemplate() {
        return BaseTemplateEntity.builder()
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .name("Escudo Base")
                .description("Protege al alumno cuando falla un desafío.")
                .icon("shield-rune")
                .defaultCoinPrice(350)
                .defaultCharges(2)
                .defaultApplicableChallenges(ChallengeApplicability.PRACTICAL_ONLY)
                .build();
    }

    private static BaseTemplateEntity boostXpTemplate() {
        return BaseTemplateEntity.builder()
                .templateId("tpl-boost-xp")
                .itemType(ItemType.BOOST_XP)
                .name("Elixir de Sabiduría (XP)")
                .icon("potion-violet")
                .defaultCoinPrice(400)
                .defaultMultiplier(new BigDecimal("1.50"))
                .defaultBoostMode(BoostMode.TTL)
                .defaultDurationMinutes(120)
                .build();
    }
}
