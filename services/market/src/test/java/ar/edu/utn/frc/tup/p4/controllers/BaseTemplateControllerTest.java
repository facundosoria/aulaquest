package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.storefront.OfferConfigurationDto;
import ar.edu.utn.frc.tup.p4.dtos.templates.BaseTemplateDto;
import ar.edu.utn.frc.tup.p4.dtos.templates.TemplateParameterConditionDto;
import ar.edu.utn.frc.tup.p4.dtos.templates.TemplateParameterDto;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.ParameterType;
import ar.edu.utn.frc.tup.p4.services.BaseTemplateService;
import ar.edu.utn.frc.tup.p4.support.OrganizationMvc;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.List;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class BaseTemplateControllerTest {

    private static final String BASE_URL = "/api/market/templates";

    private MockMvc mockMvc;

    @Mock
    private BaseTemplateService baseTemplateService;

    @InjectMocks
    private BaseTemplateController baseTemplateController;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.standaloneSetup(baseTemplateController)
                .setCustomArgumentResolvers(OrganizationMvc.resolver())
                .defaultRequest(OrganizationMvc.callerRequest())
                .setMessageConverters(RestWire.converter())
                .setControllerAdvice(new GlobalExceptionHandler())
                .addPlaceholderValue("app.api.private-path", "/api/market")
                .build();
    }

    @Test
    @DisplayName("GET /templates - 200 OK con las plantillas, sus parámetros configurables y la configuración típica")
    void getActiveTemplatesShouldReturnTemplatesWithParameters() throws Exception {
        BaseTemplateDto boostXp = BaseTemplateDto.builder()
                .templateId("tpl-boost-xp")
                .itemType(ItemType.BOOST_XP)
                .name("Elixir de Sabiduría (XP)")
                .description("Multiplica la experiencia que gana el alumno.")
                .icon("potion-violet")
                .defaultCoinPrice(400)
                .parameters(List.of(
                        TemplateParameterDto.builder()
                                .name("boostMode")
                                .label("Modo de duración")
                                .type(ParameterType.ENUM)
                                .required(true)
                                .allowedValues(List.of("TTL", "PER_EXAM"))
                                .build(),
                        TemplateParameterDto.builder()
                                .name("durationMinutes")
                                .label("Duración en minutos")
                                .type(ParameterType.INTEGER)
                                .required(true)
                                .minValue(BigDecimal.ONE)
                                .appliesWhen(new TemplateParameterConditionDto("boostMode", "TTL"))
                                .build()))
                .defaultConfiguration(OfferConfigurationDto.builder()
                        .multiplier(new BigDecimal("1.50"))
                        .boostMode(BoostMode.TTL)
                        .durationMinutes(120)
                        .build())
                .build();

        when(baseTemplateService.getActiveTemplates()).thenReturn(List.of(boostXp));

        mockMvc.perform(get(BASE_URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].template_id").value("tpl-boost-xp"))
                .andExpect(jsonPath("$[0].item_type").value("BOOST_XP"))
                .andExpect(jsonPath("$[0].name").value("Elixir de Sabiduría (XP)"))
                .andExpect(jsonPath("$[0].description").value("Multiplica la experiencia que gana el alumno."))
                .andExpect(jsonPath("$[0].icon").value("potion-violet"))
                .andExpect(jsonPath("$[0].default_coin_price").value(400))
                .andExpect(jsonPath("$[0].parameters[0].name").value("boostMode"))
                .andExpect(jsonPath("$[0].parameters[0].type").value("ENUM"))
                .andExpect(jsonPath("$[0].parameters[0].required").value(true))
                .andExpect(jsonPath("$[0].parameters[0].allowed_values[0]").value("TTL"))
                .andExpect(jsonPath("$[0].parameters[0].allowed_values[1]").value("PER_EXAM"))
                .andExpect(jsonPath("$[0].parameters[0].min_value").value(nullValue()))
                .andExpect(jsonPath("$[0].parameters[0].applies_when").value(nullValue()))
                .andExpect(jsonPath("$[0].parameters[1].min_value").value(1))
                .andExpect(jsonPath("$[0].parameters[1].applies_when.parameter").value("boostMode"))
                .andExpect(jsonPath("$[0].parameters[1].applies_when.value").value("TTL"))
                .andExpect(jsonPath("$[0].parameters[1].allowed_values").value(nullValue()))
                .andExpect(jsonPath("$[0].default_configuration.boost_mode").value("TTL"))
                .andExpect(jsonPath("$[0].default_configuration.duration_minutes").value(120))
                .andExpect(jsonPath("$[0].default_configuration.effect_summary").value(nullValue()));
    }

    @Test
    @DisplayName("GET /templates - 200 OK con lista vacía cuando no hay plantillas activas")
    void getActiveTemplatesShouldReturnEmptyArrayWhenNoTemplateIsActive() throws Exception {
        when(baseTemplateService.getActiveTemplates()).thenReturn(List.of());

        mockMvc.perform(get(BASE_URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }
}
