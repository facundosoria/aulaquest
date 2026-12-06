package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.dtos.chests.ChestRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalExternalBenefitDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import tools.jackson.databind.exc.UnrecognizedPropertyException;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("StrictJsonModule: unknown properties rejected only on annotated request DTOs (US-12002 T02)")
class StrictJsonModuleTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class))
            .withUserConfiguration(StrictJsonModule.class);

    @Test
    void applicationMapper_should_rejectUnknownProperty_onChestRequest() {
        runner.run(context -> {
            JsonMapper mapper = context.getBean(JsonMapper.class);

            assertThatThrownBy(() -> mapper.readValue("""
                    {"name": "C", "coin_price": 1, "prizes": [], "rarity_weight": {}}
                    """, ChestRequestDto.class))
                    .isInstanceOf(UnrecognizedPropertyException.class)
                    .hasMessageContaining("rarity_weight");
        });
    }

    @Test
    void applicationMapper_should_keepIgnoringUnknownProperty_onOtherDtos() {
        runner.run(context -> {
            JsonMapper mapper = context.getBean(JsonMapper.class);

            GoalExternalBenefitDto dto = mapper.readValue("""
                    {"title": "Salida al museo", "not_a_field": true}
                    """, GoalExternalBenefitDto.class);

            assertThat(dto.title()).isEqualTo("Salida al museo");
        });
    }
}
