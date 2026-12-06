package ar.edu.utn.frc.tup.p4.reporting.entities;

import ar.edu.utn.frc.tup.p4.reporting.services.kpi.NpsCounts;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/**
 * Net Promoter Score (NPS) aggregate of one course behind survey KPIs.
 * Holds counts only: no author, no teacher and no date or time (RF-ENC-04).
 */
@Entity
@Table(name = "survey_nps_summary", schema = "reporting")
@IdClass(SurveyNpsSummaryId.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class SurveyNpsSummary {

    /** Maximum character length of the course identifier. */
    private static final int COURSE_ID_LENGTH = 64;

    /** Organization that owns the course survey aggregate. */
    @Id
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Course the NPS survey belongs to. */
    @Id
    @Column(name = "course_id", nullable = false, updatable = false, length = COURSE_ID_LENGTH)
    private String courseId;

    /** Answers with score 1. */
    @Column(name = "score_1", nullable = false)
    private int score1;

    /** Answers with score 2. */
    @Column(name = "score_2", nullable = false)
    private int score2;

    /** Answers with score 3. */
    @Column(name = "score_3", nullable = false)
    private int score3;

    /** Answers with score 4. */
    @Column(name = "score_4", nullable = false)
    private int score4;

    /** Answers with score 5. */
    @Column(name = "score_5", nullable = false)
    private int score5;

    /** Answers with score 6. */
    @Column(name = "score_6", nullable = false)
    private int score6;

    /** Answers with score 7. */
    @Column(name = "score_7", nullable = false)
    private int score7;

    /** Answers with score 8. */
    @Column(name = "score_8", nullable = false)
    private int score8;

    /** Answers with score 9. */
    @Column(name = "score_9", nullable = false)
    private int score9;

    /** Answers with score 10. */
    @Column(name = "score_10", nullable = false)
    private int score10;

    /**
     * Converts entity scores into NpsCounts value object.
     *
     * @return NPS score counts
     */
    public NpsCounts toCounts() {
        return new NpsCounts(score1, score2, score3, score4, score5,
                score6, score7, score8, score9, score10);
    }
}
