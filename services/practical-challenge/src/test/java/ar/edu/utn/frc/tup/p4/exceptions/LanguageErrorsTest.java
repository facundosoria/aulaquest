package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;

import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The stable answer for a language the deployment does not serve.
 */
class LanguageErrorsTest {

    @Test
    void aDisabledLanguageAnswersTheStableCodeWithTheServedOnes() {
        ResponseEntity<ErrorApi> response = LanguageErrors.unsupported(
                new UnsupportedLanguageException("TYPESCRIPT", List.of("JAVA")));

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, response.getStatusCode());
        assertEquals("PRACTICAL_LANGUAGE_UNSUPPORTED", response.getBody().getCode());
        assertEquals("TYPESCRIPT", response.getBody().getParams().get("language"));
        assertEquals(List.of("JAVA"), response.getBody().getParams().get("enabledLanguages"));
    }

    @Test
    void aLanguageNoEnumValueCarriesAnswersTheSameCodeInsteadOfAGeneric400() {
        HttpMessageNotReadableException unreadable = unreadableBodyWithLanguage("COBOL");

        Optional<ResponseEntity<ErrorApi>> response = LanguageErrors.fromUnreadable(unreadable);

        assertTrue(response.isPresent());
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, response.get().getStatusCode());
        assertEquals("PRACTICAL_LANGUAGE_UNSUPPORTED", response.get().getBody().getCode());
        assertEquals("COBOL", response.get().getBody().getParams().get("language"));
    }

    @Test
    void anyOtherUnreadableBodyIsLeftToTheGenericAnswer() {
        HttpMessageNotReadableException other = new HttpMessageNotReadableException("broken",
                new RuntimeException("x"), new MockHttpInputMessage(new byte[0]));

        assertTrue(LanguageErrors.fromUnreadable(other).isEmpty());
    }

    private static HttpMessageNotReadableException unreadableBodyWithLanguage(String language) {
        try {
            JsonMapper.builder().build().readValue("{\"language\":\"" + language + "\"}",
                    PracticalChallengeRequest.class);
        } catch (RuntimeException failure) {
            return new HttpMessageNotReadableException("unreadable", failure, new MockHttpInputMessage(new byte[0]));
        }
        throw new AssertionError("The body should not be readable");
    }
}
