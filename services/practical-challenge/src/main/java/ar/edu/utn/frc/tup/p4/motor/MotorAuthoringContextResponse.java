package ar.edu.utn.frc.tup.p4.motor;

import ar.edu.utn.frc.tup.p4.enums.Difficulty;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Body of Motor's {@code GET /challenges/{id}/practical-authoring-context}
 * (T03's {@code practical-challenge-agreement-draft.md}, section "Professor
 * authoring verification"): this adapter reads the author and type that gate
 * the materialization, plus the title and difficulty Motor owns as the
 * academic source of truth.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@JsonIgnoreProperties(ignoreUnknown = true)
public class MotorAuthoringContextResponse {

    /**
     * The professor who owns the challenge, as Motor identifies them.
     */
    @JsonProperty("author_id")
    private String authorId;

    /**
     * The course cohort the challenge is authored for, when Motor knows it. It
     * is absent for a challenge that belongs to no cohort.
     */
    @JsonProperty("course_cohort_id")
    private String courseCohortId;

    /**
     * The type Motor holds for the challenge, {@code PRACTICAL} for the
     * challenges this service materializes.
     */
    private String type;

    /**
     * The title Motor decided for the challenge.
     */
    private String title;

    /**
     * The difficulty Motor decided for the challenge.
     */
    private Difficulty difficulty;

    /** Motor marks the IDE tutorial; an older Motor omits it (false). */
    @JsonProperty("ide_tutorial")
    private Boolean ideTutorial;
}
