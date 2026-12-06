package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;

import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * An unordered selection of catalog technology ids, resolved into the fields challenge creation already takes.
 * The selection is a set: order and repetition never change the answer.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class TechnologySelectionRequest {

    /** Catalog technology ids, such as {@code java} or {@code javascript}. */
    private List<String> technologies;

    /** What a standalone JavaScript selection executes as; the answer to a clarification. */
    @JsonProperty("execution_function")
    private ExecutionFunction executionFunction;

    /** The challenge type the selection is for; absent means the default type of the resolved language. */
    @JsonProperty("challenge_type")
    private ChallengeType challengeType;

    /** Composition version the client is written against; absent means the current one. */
    @JsonProperty("composition_version")
    private Integer compositionVersion;

    /**
     * The web stack the challenge will name at creation; absent means none. With it, the answer applies the rule
     * creation applies to a stack: the stack must agree with the selected language and persistence.
     */
    @JsonProperty("stack_id")
    private String stackId;

    /**
     * A selection that names no stack, as every request did before {@code stack_id} existed.
     * @param ids catalog technology ids
     * @param function what a standalone JavaScript selection executes as
     * @param type the challenge type the selection is for
     * @param version composition version the client is written against
     */
    public TechnologySelectionRequest(List<String> ids, ExecutionFunction function,
            ChallengeType type, Integer version) {
        this(ids, function, type, version, null);
    }
}
