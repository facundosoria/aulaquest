package ar.edu.utn.frc.tup.p4.dtos.auction;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import tools.jackson.databind.ObjectMapper;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Launch rules of Taiga #5349: 1 hour to 14 days, a visible-only final phase
 * shorter than the duration, a visible-only positive increment and a
 * non-negative base.
 */
@DisplayName("AuctionLaunchDto: the launch rules of Taiga #5349")
class AuctionLaunchDtoValidationTest {

    private static ValidatorFactory factory;

    private static Validator validator;

    @BeforeAll
    static void openValidator() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        factory.close();
    }

    /**
     * Builds a launch of a 3-day VISIBLE auction, the accepted shape, letting
     * the case override the fields it exercises.
     *
     * @param custom field overrides of the case
     * @return the payload under test
     */
    private static AuctionLaunchDto launch(Consumer<AuctionLaunchDto.AuctionLaunchDtoBuilder> custom) {
        AuctionLaunchDto.AuctionLaunchDtoBuilder builder = AuctionLaunchDto.builder()
                .lot(new ObjectMapper().createObjectNode().put("template_id", "shield"))
                .mode(AuctionMode.VISIBLE)
                .durationMinutes(4_320)
                .finalPhaseMinutes(30)
                .minIncrement(BigDecimal.valueOf(5))
                .baseAmount(BigDecimal.valueOf(120));
        custom.accept(builder);
        return builder.build();
    }

    private static Set<String> invalidProperties(AuctionLaunchDto dto) {
        return validator.validate(dto).stream()
                .map(violation -> violation.getPropertyPath().toString())
                .collect(Collectors.toSet());
    }

    private static String messageOf(AuctionLaunchDto dto, String property) {
        return validator.validate(dto).stream()
                .filter(violation -> violation.getPropertyPath().toString().equals(property))
                .map(ConstraintViolation::getMessage)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Sin violación para " + property));
    }

    private static void assertAccepted(AuctionLaunchDto dto) {
        assertThat(validator.validate(dto)).isEmpty();
    }

    @Nested
    @DisplayName("S1 duración: 1 hora a 14 días, ambos bordes inclusive")
    class Duration {

        @Test
        @DisplayName("acepta una subasta de 3 días")
        void should_acceptTheLaunch_when_durationIsThreeDays() {
            assertAccepted(launch(builder -> {
            }));
        }

        @Test
        @DisplayName("acepta el borde de 1 hora")
        void should_acceptTheLaunch_when_durationIsTheOneHourBound() {
            assertAccepted(launch(builder -> builder.durationMinutes(60).finalPhaseMinutes(30)));
        }

        @Test
        @DisplayName("acepta el borde de 14 días")
        void should_acceptTheLaunch_when_durationIsTheFourteenDayBound() {
            assertAccepted(launch(builder -> builder.durationMinutes(20_160).finalPhaseMinutes(30)));
        }

        @Test
        @DisplayName("rechaza 15 días")
        void should_rejectTheDuration_when_itExceedsFourteenDays() {
            assertThat(invalidProperties(launch(builder -> builder.durationMinutes(21_600))))
                    .contains("durationMinutes");
        }

        @Test
        @DisplayName("rechaza 59 minutos")
        void should_rejectTheDuration_when_itIsBelowOneHour() {
            assertThat(invalidProperties(launch(builder -> builder.durationMinutes(59).finalPhaseMinutes(30))))
                    .contains("durationMinutes");
        }

        @Test
        @DisplayName("rechaza la duración ausente")
        void should_rejectTheDuration_when_itIsMissing() {
            assertThat(invalidProperties(launch(builder -> builder.durationMinutes(null))))
                    .contains("durationMinutes");
        }
    }

    @Nested
    @DisplayName("S2 fase final: obligatoria y menor que la duración solo en VISIBLE")
    class FinalPhase {

        @Test
        @DisplayName("rechaza la fase final ausente en puja visible")
        void should_rejectTheLaunch_when_finalPhaseIsMissingInVisibleMode() {
            assertThat(invalidProperties(launch(builder -> builder.finalPhaseMinutes(null))))
                    .contains("finalPhaseValid");
        }

        @Test
        @DisplayName("rechaza la fase final en cero")
        void should_rejectTheFinalPhase_when_itIsZero() {
            assertThat(invalidProperties(launch(builder -> builder.finalPhaseMinutes(0))))
                    .contains("finalPhaseValid");
        }

        @Test
        @DisplayName("rechaza la fase final igual a la duración")
        void should_rejectTheFinalPhase_when_itEqualsTheDuration() {
            assertThat(invalidProperties(launch(builder -> builder.durationMinutes(60).finalPhaseMinutes(60))))
                    .contains("finalPhaseValid");
        }

        @Test
        @DisplayName("acepta un minuto menos que la duración")
        void should_acceptTheFinalPhase_when_itIsOneMinuteShorterThanTheDuration() {
            assertAccepted(launch(builder -> builder.durationMinutes(60).finalPhaseMinutes(59)));
        }

        @Test
        @DisplayName("rechaza la fase final informada en puja ciega")
        void should_rejectTheLaunch_when_finalPhaseIsInformedInBlindMode() {
            assertThat(invalidProperties(launch(builder -> builder.mode(AuctionMode.BLIND))))
                    .contains("finalPhaseValid");
        }

        @Test
        @DisplayName("acepta la puja ciega sin fase final ni incremento")
        void should_acceptTheLaunch_when_blindModeOmitsTheFinalPhase() {
            assertAccepted(launch(builder -> builder.mode(AuctionMode.BLIND).finalPhaseMinutes(null)
                    .minIncrement(null)));
        }
    }

    @Nested
    @DisplayName("S3 incremento mínimo y base")
    class IncrementAndBase {

        @Test
        @DisplayName("acepta el incremento ausente")
        void should_acceptTheLaunch_when_minIncrementIsAbsent() {
            assertAccepted(launch(builder -> builder.minIncrement(null)));
        }

        @Test
        @DisplayName("acepta el incremento positivo en puja visible")
        void should_acceptTheLaunch_when_minIncrementIsPositiveInVisibleMode() {
            assertAccepted(launch(builder -> builder.minIncrement(BigDecimal.ONE)));
        }

        @Test
        @DisplayName("rechaza el incremento en cero")
        void should_rejectTheIncrement_when_itIsZero() {
            assertThat(invalidProperties(launch(builder -> builder.minIncrement(BigDecimal.ZERO))))
                    .contains("minIncrementValid");
        }

        @Test
        @DisplayName("rechaza el incremento negativo")
        void should_rejectTheIncrement_when_itIsNegative() {
            assertThat(invalidProperties(launch(builder -> builder.minIncrement(BigDecimal.valueOf(-1)))))
                    .contains("minIncrementValid");
        }

        @Test
        @DisplayName("rechaza el incremento informado en puja ciega")
        void should_rejectTheLaunch_when_minIncrementIsInformedInBlindMode() {
            assertThat(invalidProperties(launch(builder -> builder.mode(AuctionMode.BLIND)
                    .finalPhaseMinutes(null))))
                    .contains("minIncrementValid");
        }

        @Test
        @DisplayName("rechaza la base negativa")
        void should_rejectTheBase_when_itIsNegative() {
            assertThat(invalidProperties(launch(builder -> builder.baseAmount(BigDecimal.valueOf(-1)))))
                    .contains("baseAmount");
        }

        @Test
        @DisplayName("acepta la base en cero")
        void should_acceptTheBase_when_itIsZero() {
            assertAccepted(launch(builder -> builder.baseAmount(BigDecimal.ZERO)));
        }

        @Test
        @DisplayName("acepta la base ausente")
        void should_acceptTheBase_when_itIsAbsent() {
            assertAccepted(launch(builder -> builder.baseAmount(null)));
        }
    }

    @Nested
    @DisplayName("Campos obligatorios y mensajes de las dos reglas de modo")
    class MandatoryFields {

        @Test
        @DisplayName("exige la oferta, el modo y la duración")
        void should_rejectTheLaunch_when_theMandatoryFieldsAreMissing() {
            assertThat(invalidProperties(launch(builder -> builder.lot(null).mode(null)
                    .durationMinutes(null))))
                    .contains("lot", "mode", "durationMinutes");
        }

        @Test
        @DisplayName("no reporta reglas de modo cuando falta el modo")
        void should_notReportTheModeDependentRules_when_theModeIsMissing() {
            assertThat(invalidProperties(launch(builder -> builder.mode(null).finalPhaseMinutes(null)
                    .minIncrement(BigDecimal.ONE))))
                    .contains("mode")
                    .doesNotContain("finalPhaseValid", "minIncrementValid");
        }

        @Test
        @DisplayName("mantiene estables los mensajes de las dos reglas de modo")
        void should_keepTheMessagesOfTheTwoModeDependentRules() {
            assertThat(messageOf(launch(builder -> builder.finalPhaseMinutes(null)), "finalPhaseValid"))
                    .isEqualTo("La fase final es obligatoria en la puja visible, mayor que 0 y menor que la "
                            + "duración; en la puja ciega no se informa.");
            assertThat(messageOf(launch(builder -> builder.minIncrement(BigDecimal.ZERO)), "minIncrementValid"))
                    .isEqualTo("El incremento mínimo solo aplica en la puja visible y, si viene, debe ser mayor "
                            + "que 0.");
        }
    }
}
