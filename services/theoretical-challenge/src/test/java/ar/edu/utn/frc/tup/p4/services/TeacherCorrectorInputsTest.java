package ar.edu.utn.frc.tup.p4.services;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.dtos.corrections.KeyTermDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.OpenAnswerCorrectionRequest;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.Arrays;
import java.util.List;

class TeacherCorrectorInputsTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final OpenAnswerCorrectionRequest REQUEST = new OpenAnswerCorrectionRequest("Enunciado",
            "Respuesta", "Modelo", null, null, null, null, null, null, null, null);

    @Test
    @DisplayName("llm 4.109.0 - sin nada guardado el pedido y la clave son los de siempre")
    void withoutInputsTheRequestAndTheKeyDoNotChange() {
        final OpenAnswerCorrectionRequest applied = TeacherCorrectorInputs.apply(MAPPER, REQUEST,
                TeacherCorrectorInputs.NONE);

        assertThat(applied).isEqualTo(REQUEST);
        assertThat(MAPPER.writeValueAsString(applied)).doesNotContain("key_terms");
        assertThat(TeacherCorrectorInputs.suggestionKey(7L, TeacherCorrectorInputs.NONE))
                .isEqualTo(SuggestionIdempotencyKey.of(7L));
    }

    @Test
    @DisplayName("llm 4.109.0 - con terminos guardados viajan en snake_case y la clave cambia")
    void theStoredInputsTravelWithTheRequest() {
        final var inputs = new ManualCorrectionRepository.CorrectorInputs(
                "[{\"term\":\"sube\",\"synonyms\":[\"aumenta\"]},{\"term\":\"valor puntual\",\"synonyms\":[]}]", 2);

        final String json = MAPPER.writeValueAsString(TeacherCorrectorInputs.apply(MAPPER, REQUEST, inputs));

        assertThat(json).contains("\"key_terms\":[{\"term\":\"sube\",\"synonyms\":[\"aumenta\"]},"
                + "{\"term\":\"valor puntual\",\"synonyms\":[]}]");
        assertThat(TeacherCorrectorInputs.suggestionKey(7L, inputs)).isEqualTo(SuggestionIdempotencyKey.of(7L, 2))
                .isNotEqualTo(SuggestionIdempotencyKey.of(7L));
    }

    @Test
    @DisplayName("llm 4.109.0 - un JSON roto, que no es una lista o con terminos vacios se lee como sin terminos")
    void brokenOrEmptyJsonMeansNoInputs() {
        assertThat(TeacherCorrectorInputs.keyTerms(MAPPER, "no es json")).isEmpty();
        assertThat(TeacherCorrectorInputs.keyTerms(MAPPER, "{\"term\":\"sube\"}")).isEmpty();
        assertThat(TeacherCorrectorInputs.keyTerms(MAPPER, null)).isEmpty();
        assertThat(TeacherCorrectorInputs.keyTerms(MAPPER, "[{\"term\":\" \"},{\"term\":\"sube\",\"synonyms\":"
                + "[\"\",null,\"aumenta\"]}]")).containsExactly(new KeyTermDto("sube", List.of("aumenta")));
    }

    @Test
    @DisplayName("llm 4.109.0 - se guarda recortado y sin repetidos; vacio se guarda como null")
    void writingCleansAndEmptyIsNull() {
        assertThat(TeacherCorrectorInputs.keyTermsJson(MAPPER, List.of(new KeyTermDto(" ", null)))).isNull();
        assertThat(TeacherCorrectorInputs.keyTermsJson(MAPPER, null)).isNull();
        assertThat(TeacherCorrectorInputs.keyTermsJson(MAPPER, List.of(new KeyTermDto(" sube ",
                Arrays.asList("aumenta", null, "SUBE", " aumenta")))))
                .isEqualTo("[{\"term\":\"sube\",\"synonyms\":[\"aumenta\"]}]");
    }
}
