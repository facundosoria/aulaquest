package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.PersistenceKind;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import org.hibernate.validator.constraints.UUID;

import java.util.List;

/**
 * Data to create a practical challenge: the complete challenge data, or the
 * Motor hand-off (the challenge id and the course the professor is authoring
 * for), whose metadata is read from Motor's authoring context. A request with
 * only part of the data is rejected.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@SuppressWarnings("PMD.CommentSize")
public class PracticalChallengeRequest {

    /**
     * The challenge id, generated and provided by Motor.
     */
    @NotBlank(message = "The challengeId is required")
    @UUID(message = "The challengeId must be a UUID")
    @JsonProperty("challenge_id")
    private String challengeId;

    /**
     * The challenge title, decided by Motor.
     */
    private String title;

    /**
     * The statement written by the teacher.
     */
    private String statement;

    /**
     * The challenge difficulty, decided by Motor.
     */
    private Difficulty difficulty;

    /**
     * The challenge type.
     */
    private ChallengeType type;

    /**
     * The challenge programming language.
     */
    private ProgrammingLanguage language;

    /**
     * Frontend paired with a Java challenge. Missing values preserve the legacy
     * backend-only challenge shape.
     */
    @JsonProperty("frontend_kind")
    private FrontendKind frontendKind;

    /**
     * The course the challenge belongs to. It drives the Git configuration
     * (organization, provider) used to provision the challenge template and
     * the student workspaces.
     */
    @JsonProperty("course_id")
    private String courseId;

    /**
     * The course cohort the challenge belongs to (U20). It is the reference that
     * resolves the Git configuration; it is optional so rows and callers created
     * before the cohort contract keep working, falling back to {@link #courseId}.
     */
    @JsonProperty("course_cohort_id")
    private String courseCohortId;

    /**
     * Version of the execution composition the request is written against. Absent keeps the legacy
     * shape, which carries no explicit execution function.
     */
    @JsonProperty("composition_version")
    private Integer compositionVersion;

    /**
     * What a standalone JavaScript challenge executes as. It is not the actor authorization of the
     * catalog, and it is only valid for standalone JavaScript.
     */
    @JsonProperty("execution_function")
    private ExecutionFunction executionFunction;

    /**
     * Optional catalog technology ids the author picked. When present the authoritative resolver turns them into
     * the language, frontend kind, version and function, and any of those fields sent next to them must agree.
     */
    private List<String> technologies;

    /**
     * Application persistence of a Java challenge. Absent means none; it needs a composition version.
     */
    @JsonProperty("persistence_kind")
    private PersistenceKind persistenceKind;

    /**
     * Optional id of the web stack the challenge runs as, taken from the stack contract. When it is present the
     * challenge template is generated from the template that stack is pinned to; absent keeps the base template
     * the challenge type and the deployment already selected.
     */
    @JsonProperty("stack_id")
    private String stackId;

    /**
     * Marks the challenge as the IDE tutorial. Absent or false is a normal challenge. A hand-off takes the
     * value from Motor's authoring context, which is the one that owns the mark.
     */
    @JsonProperty("ide_tutorial")
    private Boolean ideTutorial;

    /**
     * Constructor for callers written before application persistence existed.
     * @param initialChallengeId challenge id
     * @param initialTitle title
     * @param initialStatement statement
     * @param initialDifficulty difficulty
     * @param initialType challenge type
     * @param initialLanguage programming language
     * @param initialFrontendKind frontend paired with a Java challenge
     * @param initialCourseId course id
     * @param initialCourseCohortId course cohort
     * @param initialCompositionVersion composition version
     * @param initialExecutionFunction execution function
     * @param initialTechnologies selected technology ids
     */
    public PracticalChallengeRequest(String initialChallengeId, String initialTitle, String initialStatement,
            Difficulty initialDifficulty, ChallengeType initialType, ProgrammingLanguage initialLanguage,
            FrontendKind initialFrontendKind, String initialCourseId, String initialCourseCohortId,
            Integer initialCompositionVersion, ExecutionFunction initialExecutionFunction,
            List<String> initialTechnologies) {
        this(initialChallengeId, initialTitle, initialStatement, initialDifficulty, initialType, initialLanguage,
                initialFrontendKind, initialCourseId, initialCourseCohortId, initialCompositionVersion,
                initialExecutionFunction, initialTechnologies, null, null, null);
    }

    /**
     * Compatibility constructor for callers written before the execution composition existed.
     * @param initialChallengeId challenge id
     * @param initialTitle title
     * @param initialStatement statement
     * @param initialDifficulty difficulty
     * @param initialType challenge type
     * @param initialLanguage programming language
     * @param initialFrontendKind frontend paired with a Java challenge
     * @param initialCourseId course id
     * @param initialCourseCohortId course cohort
     */
    public PracticalChallengeRequest(String initialChallengeId, String initialTitle, String initialStatement,
            Difficulty initialDifficulty, ChallengeType initialType, ProgrammingLanguage initialLanguage,
            FrontendKind initialFrontendKind, String initialCourseId, String initialCourseCohortId) {
        this(initialChallengeId, initialTitle, initialStatement, initialDifficulty, initialType, initialLanguage,
                initialFrontendKind, initialCourseId, initialCourseCohortId, null, null, null);
    }

    /**
     * Compatibility constructor for callers that do not supply the cohort yet.
     * @param initialChallengeId challenge id
     * @param initialTitle title
     * @param initialStatement statement
     * @param initialDifficulty difficulty
     * @param initialType challenge type
     * @param initialLanguage programming language
     * @param initialCourseId course id
     */
    public PracticalChallengeRequest(String initialChallengeId, String initialTitle, String initialStatement,
            Difficulty initialDifficulty, ChallengeType initialType, ProgrammingLanguage initialLanguage,
            String initialCourseId) {
        this(initialChallengeId, initialTitle, initialStatement, initialDifficulty, initialType, initialLanguage,
                null, initialCourseId, null);
    }

    /**
     * Whether the request is the Motor hand-off (challenge id and course, with
     * the challenge type and language optional) or the complete challenge
     * data; the course is required in both, and a partial record payload
     * (title, statement or difficulty without the rest) is rejected.
     * @return whether the payload is well formed
     */
    @AssertTrue(message = "Provide either only the challengeId and the courseId (Motor hand-off, with "
            + "an optional type and language) or the complete challenge data: title, statement, "
            + "difficulty, type, language, courseId")
    @JsonIgnore
    public boolean isHandOffOrCompletePayload() {
        if (courseId == null || courseId.isBlank()) {
            return false;
        }
        boolean carriesRecordData = title != null || statement != null || difficulty != null;
        return !carriesRecordData || isCompletePayload();
    }

    /**
     * Whether every field of the complete creation payload is present and
     * filled.
     * @return whether the complete payload is well formed
     */
    private boolean isCompletePayload() {
        return title != null && !title.isBlank()
                && statement != null && !statement.isBlank()
                && difficulty != null
                && type != null
                && (language != null || type == ChallengeType.SQL_QUERY)
                && courseId != null && !courseId.isBlank();
    }
}
