package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Locks the ingestion advice to a typed {@code ResponseEntity<ErrorApi>} on every method that
 * answers with a response, so a wildcard or raw type cannot hide a non-Problem Details body.
 */
class AssessmentIngestionHandlerReturnTypesTest {

    @Test
    void everyResponseMethodReturnsAResponseEntityOfErrorApi() {
        List<Method> responding = Arrays.stream(AssessmentIngestionExceptionHandler.class.getDeclaredMethods())
                .filter(method -> ResponseEntity.class.isAssignableFrom(method.getReturnType()))
                .toList();

        assertThat(responding).extracting(Method::getName)
                .contains("handle", "handleRateLimited", "handleBodyFailure", "chainBreak", "problem");
        for (Method method : responding) {
            Type returned = method.getGenericReturnType();
            assertThat(returned).as("%s must not return a raw ResponseEntity", method.getName())
                    .isInstanceOf(ParameterizedType.class);
            assertThat(((ParameterizedType) returned).getActualTypeArguments())
                    .as("%s must return ResponseEntity<ErrorApi>", method.getName())
                    .containsExactly(ErrorApi.class);
        }
    }
}
