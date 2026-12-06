package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengePagedResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeSummaryResponse;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class PracticalChallengeOpenApiTest {

    private static Method findAllMethod() throws NoSuchMethodException {
        return PracticalChallengeController.class.getDeclaredMethod("findAll",
                String.class, Integer.class, Integer.class, Authentication.class);
    }

    @Test
    void findAllDocumentsArrayOrPagedSchemaInSuccessResponse() throws Exception {
        ApiResponses apiResponses = findAllMethod().getAnnotation(ApiResponses.class);
        assertThat(apiResponses).isNotNull();

        Map<String, ApiResponse> byCode = Arrays.stream(apiResponses.value())
                .collect(Collectors.toMap(ApiResponse::responseCode, r -> r));

        ApiResponse ok = byCode.get("200");
        assertThat(ok).isNotNull();
        assertThat(ok.content()).hasSize(1);

        Content content = ok.content()[0];
        Schema schema = content.schema();
        assertThat(schema).isNotNull();
        assertThat(schema.oneOf()).containsExactly(
                PracticalChallengeSummaryResponse[].class,
                PracticalChallengePagedResponse.class
        );
    }
}
