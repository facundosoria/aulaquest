package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.PersistenceKind;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Full detail of a practical challenge.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@SuppressWarnings("PMD.CommentSize")
public class PracticalChallengeResponse {

    /**
     * The challenge id.
     */
    private String id;

    /**
     * The challenge title.
     */
    private String title;

    /**
     * The challenge statement.
     */
    private String statement;

    /**
     * The challenge difficulty.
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
     * Frontend paired with the challenge, or {@link FrontendKind#NONE} when it
     * is a backend-only challenge.
     */
    @JsonProperty("frontend_kind")
    private FrontendKind frontendKind;

    /**
     * The URL of the Git repository containing the challenge's base code
     * and test cases.
     */
    @JsonProperty("repository_url")
    private String repositoryUrl;

    /**
     * The commit of the repository that fixes the challenge's current
     * content version.
     */
    @JsonProperty("version_commit_sha")
    private String versionCommitSha;

    /**
     * The course cohort the challenge belongs to (U20), or null for rows created
     * before the cohort contract.
     */
    @JsonProperty("course_cohort_id")
    private String courseCohortId;

    /**
     * Where the template repository of the challenge stands. Present while the
     * asynchronous provisioning is on or the challenge is not READY; an absent
     * value means READY, exactly like a challenge that predates the column.
     */
    @JsonProperty("provisioning_status")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private ProvisioningStatus provisioningStatus;

    /**
     * Stable code of the failure, present only when the provisioning is FAILED.
     */
    @JsonProperty("provisioning_error_code")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String provisioningErrorCode;

    /**
     * Version of the execution composition the challenge was published with. Absent for a challenge
     * that predates it: such a challenge keeps its legacy meaning and declares no execution function.
     */
    @JsonProperty("composition_version")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Integer compositionVersion;

    /**
     * What a standalone JavaScript challenge executes as; absent when it was never declared.
     */
    @JsonProperty("execution_function")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private ExecutionFunction executionFunction;

    /**
     * Application persistence of the challenge; absent for a challenge with none.
     */
    @JsonProperty("persistence_kind")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private PersistenceKind persistenceKind;

    /**
     * Web stack the challenge was created with; absent when it names none.
     */
    @JsonProperty("stack_id")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String stackId;

    /**
     * Whether the provisioned tree keeps its project under the backend component root; absent when false.
     */
    @JsonProperty("components_layout")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean componentsLayout;

    /**
     * Constructor for callers written before application persistence existed.
     * @param id challenge id
     * @param title challenge title
     * @param statement challenge statement
     * @param difficulty challenge difficulty
     * @param type challenge type
     * @param language programming language
     * @param frontendKind paired frontend
     * @param repositoryUrl challenge repository
     * @param versionCommitSha challenge content commit
     * @param courseCohortId course cohort
     * @param provisioningStatus provisioning state
     * @param provisioningErrorCode provisioning error
     * @param compositionVersion composition version
     * @param executionFunction execution function
     */
    public PracticalChallengeResponse(String id, String title, String statement, Difficulty difficulty,
            ChallengeType type, ProgrammingLanguage language, FrontendKind frontendKind, String repositoryUrl,
            String versionCommitSha, String courseCohortId, ProvisioningStatus provisioningStatus,
            String provisioningErrorCode, Integer compositionVersion, ExecutionFunction executionFunction) {
        this(id, title, statement, difficulty, type, language, frontendKind, repositoryUrl, versionCommitSha,
                courseCohortId, provisioningStatus, provisioningErrorCode, compositionVersion, executionFunction,
                null, null, null);
    }

    /**
     * Compatibility constructor for callers written before the execution composition existed.
     * @param id challenge id
     * @param title challenge title
     * @param statement challenge statement
     * @param difficulty challenge difficulty
     * @param type challenge type
     * @param language programming language
     * @param frontendKind paired frontend
     * @param repositoryUrl challenge repository
     * @param versionCommitSha challenge content commit
     * @param courseCohortId course cohort
     * @param provisioningStatus provisioning state
     * @param provisioningErrorCode provisioning error
     */
    public PracticalChallengeResponse(String id, String title, String statement, Difficulty difficulty,
            ChallengeType type, ProgrammingLanguage language, FrontendKind frontendKind, String repositoryUrl,
            String versionCommitSha, String courseCohortId, ProvisioningStatus provisioningStatus,
            String provisioningErrorCode) {
        this(id, title, statement, difficulty, type, language, frontendKind, repositoryUrl, versionCommitSha,
                courseCohortId, provisioningStatus, provisioningErrorCode, null, null);
    }

    /**
     * Backwards-compatible constructor for callers that do not declare a frontend.
     * @param id challenge id
     * @param title challenge title
     * @param statement challenge statement
     * @param difficulty challenge difficulty
     * @param type challenge type
     * @param language programming language
     * @param repositoryUrl challenge repository
     * @param versionCommitSha challenge content commit
     * @param courseCohortId course cohort
     * @param provisioningStatus provisioning state
     * @param provisioningErrorCode provisioning error
     */
    public PracticalChallengeResponse(String id, String title, String statement, Difficulty difficulty,
            ChallengeType type, ProgrammingLanguage language, String repositoryUrl, String versionCommitSha,
            String courseCohortId, ProvisioningStatus provisioningStatus, String provisioningErrorCode) {
        this(id, title, statement, difficulty, type, language, FrontendKind.NONE, repositoryUrl,
                versionCommitSha, courseCohortId, provisioningStatus, provisioningErrorCode);
    }

}
