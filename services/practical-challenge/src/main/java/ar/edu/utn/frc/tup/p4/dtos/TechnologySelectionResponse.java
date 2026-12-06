package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.PersistenceKind;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * The authoritative answer for a selection of technologies. When {@code status} is RESOLVED, {@code language},
 * {@code frontend_kind}, {@code composition_version} and {@code execution_function} are exactly the fields to send to
 * challenge creation; the answer is computed on read and nothing is stored.
 * @param catalogVersion version of the catalog that answered
 * @param selection the canonical set, in catalog order
 * @param status RESOLVED, NEEDS_CLARIFICATION or UNSUPPORTED
 * @param language the challenge language, set when RESOLVED
 * @param frontendKind the frontend paired with a Java challenge, set when RESOLVED
 * @param compositionVersion the composition version to send, set when RESOLVED
 * @param executionFunction the function of a standalone JavaScript challenge, set when RESOLVED for it
 * @param components what each selected technology does, set when RESOLVED
 * @param questions what to ask the author, set when NEEDS_CLARIFICATION
 * @param unsupportedReason stable code, set when UNSUPPORTED
 * @param message human-readable explanation, set when not RESOLVED
 * @param persistenceKind the application persistence of a Java challenge, set when RESOLVED with H2
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList"})
public record TechnologySelectionResponse(
        @JsonProperty("catalog_version") int catalogVersion,
        @JsonProperty("selection") List<String> selection,
        @JsonProperty("status") String status,
        @JsonProperty("language") ProgrammingLanguage language,
        @JsonProperty("frontend_kind") FrontendKind frontendKind,
        @JsonProperty("composition_version") Integer compositionVersion,
        @JsonProperty("execution_function") ExecutionFunction executionFunction,
        @JsonProperty("components") List<Component> components,
        @JsonProperty("questions") List<Question> questions,
        @JsonProperty("unsupported_reason") String unsupportedReason,
        @JsonProperty("message") String message,
        @JsonProperty("persistence_kind") @JsonInclude(JsonInclude.Include.NON_NULL)
        PersistenceKind persistenceKind) {

    /**
     * One selected technology and what it does.
     * @param technology the catalog id
     * @param role BACKEND or FRONTEND, the function it executes as (not an actor authorization role)
     * @param runtime what executes it
     */
    public record Component(
            @JsonProperty("technology") String technology,
            @JsonProperty("role") String role,
            @JsonProperty("runtime") String runtime) {
    }

    /**
     * A choice the author has to make before the selection resolves.
     * @param id stable id of the question, also the name of the request field that answers it
     * @param technologies the technologies the question is about
     * @param options the accepted answers
     * @param reason why the question is asked
     */
    public record Question(
            @JsonProperty("id") String id,
            @JsonProperty("technologies") List<String> technologies,
            @JsonProperty("options") List<String> options,
            @JsonProperty("reason") String reason) {
    }
}
