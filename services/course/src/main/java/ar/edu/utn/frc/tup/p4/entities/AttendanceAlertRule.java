package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** How a cohort treats one type of suspicion alert: its level and whether the professor sees it. */
@SuppressWarnings("PMD.CommentSize")
@Embeddable
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class AttendanceAlertRule {

    /** Level the alert of this type is shown with. */
    @Enumerated(EnumType.STRING)
    @Column(name = "level", nullable = false, length = AttendanceAudited.ENUM_LENGTH)
    private AttendanceAlertLevel level;

    /** Whether alerts of this type are shown. */
    @Column(name = "visible", nullable = false)
    private boolean visible = true;
}
