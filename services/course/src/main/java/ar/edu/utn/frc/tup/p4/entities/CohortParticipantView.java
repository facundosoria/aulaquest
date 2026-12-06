package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.entities.projections.CohortParticipantProjection;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.Synchronize;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Read-only immutable entity mapping the view_cohort_participants view.
 */
@Entity
@Table(name = "view_cohort_participants")
@Immutable
@Synchronize({"enrollment", "course_cohort_professor", "student_roster", "enrollment_withdrawal"})
@Getter
@NoArgsConstructor
public class CohortParticipantView implements CohortParticipantProjection {

    /** Identifier of the participant record (enrollment, professor or roster ID). */
    @Id
    private UUID id;

    /** Associated course cohort identifier. */
    @Column(name = "course_cohort_id")
    private UUID courseCohortId;

    /** External identifier of the user account. */
    @Column(name = "user_id")
    private UUID userId;

    /** First name of the participant. */
    @Column(name = "first_name")
    private String firstName;

    /** Last name of the participant. */
    @Column(name = "last_name")
    private String lastName;

    /** Institutional email address. */
    @Column(name = "email")
    private String email;

    /** Participant role in the cohort. */
    @Column(name = "role")
    private String role;

    /** Status of the participant. */
    @Column(name = "status")
    private String status;

    /** Assigned cohort group identifier, if any. */
    @Column(name = "group_id")
    private UUID groupId;

    /** Assigned cohort group name, if any. */
    @Column(name = "group_name")
    private String groupName;

    /** Timestamp of last connection. */
    @Column(name = "last_connection_datetime")
    private LocalDateTime lastConnectionDatetime;

    /** Timestamp of enrollment or assignment. */
    @Column(name = "enrolled_datetime")
    private LocalDateTime enrolledDatetime;

    /** Student number (legajo) of the enrollment, if any. */
    @Column(name = "student_number")
    private String studentNumber;

    /** Lower case name, email and student number without accents. */
    @Column(name = "search_text")
    private String searchText;
}
