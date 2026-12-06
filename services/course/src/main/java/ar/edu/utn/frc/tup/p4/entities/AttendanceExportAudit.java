package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/** One export of the attendance history; the creation columns tell who and when. */
@Entity
@Table(name = "attendance_export_audit")
@Getter
@Setter
@NoArgsConstructor
public class AttendanceExportAudit extends AttendanceAudited {

    /** Cohort whose history was exported. */
    @Column(name = "course_cohort_id", nullable = false)
    private UUID courseCohortId;
}
