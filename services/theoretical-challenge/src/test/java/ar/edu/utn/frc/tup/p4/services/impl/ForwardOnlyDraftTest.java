package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.NullNode;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** HU107-CA1 · HU74: FORWARD_ONLY no deja cambiar ni borrar una respuesta ya dada. */
class ForwardOnlyDraftTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static DraftAnswers.StoredAnswer answer(final long version, final String response) {
        return new DraftAnswers.StoredAnswer(version, response == null ? null : MAPPER.readTree(response));
    }

    @Test
    @DisplayName("HU107-CA1 · HU74: una respuesta guardada sin contenido (null o JSON null) no obliga a conservarla")
    void anEmptyStoredResponseNeedsNotBeKept() {
        final List<DraftAnswers.StoredAnswer> stored = List.of(answer(1L, null),
                new DraftAnswers.StoredAnswer(2L, NullNode.getInstance()));

        assertThatCode(() -> ForwardOnlyDraft.requireKept(stored, List.of())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("HU107-CA1 · HU74: repetir igual una respuesta dada, y sumar una nueva, es valido")
    void keepingAGivenAnswerAndAddingAnotherIsAllowed() {
        final List<DraftAnswers.StoredAnswer> stored = List.of(answer(1L, "{\"value\":1}"));
        final List<DraftAnswers.StoredAnswer> incoming = List.of(answer(2L, "{\"value\":2}"), answer(1L, "{\"value\":1}"));

        assertThatCode(() -> ForwardOnlyDraft.requireKept(stored, incoming)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("HU107-CA1 · HU74: cambiar o dejar fuera una respuesta ya dada da 409 THEORY_ATTEMPT_FORWARD_ONLY")
    void changingOrDroppingAGivenAnswerIsAConflict() {
        final List<DraftAnswers.StoredAnswer> stored = List.of(answer(1L, "{\"value\":1}"));

        for (final List<DraftAnswers.StoredAnswer> incoming
                : List.of(List.of(answer(1L, "{\"value\":9}")), List.<DraftAnswers.StoredAnswer>of())) {
            assertThatThrownBy(() -> ForwardOnlyDraft.requireKept(stored, incoming))
                    .isInstanceOfSatisfying(TheoryException.class, rejected -> {
                        assertThat(rejected.code()).isEqualTo(TheoryErrorCode.THEORY_ATTEMPT_FORWARD_ONLY);
                        assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                        assertThat(rejected.getReason()).isEqualTo(ForwardOnlyDraft.ALREADY_ANSWERED);
                    });
        }
    }
}
