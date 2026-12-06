package com.utn.socialnotifications.notifications.iagovernance.dto;

import com.utn.socialnotifications.notifications.iagovernance.model.CourseProjection;
import com.utn.socialnotifications.notifications.iagovernance.model.ProjectedCourseStatus;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.UUID;

/**
 * Calendar data of a course or cohort, reported service to service (G02 HU2/6, T03).
 *
 * <p>This is the intake the preventive scan needs in order to know a cohort exists at all: its
 * lifecycle status, when it starts and who its docente titular is. The courses domain owns every
 * one of these fields; this service only projects them.
 *
 * <p><b>Provisional.</b> The courses domain does not publish an event while a cohort is still in
 * DRAFT, which is precisely the state the preventive rule is about, so until that contract exists
 * the data arrives through this endpoint. It is a full snapshot, not a patch: every field is
 * overwritten with what the caller reports. See
 * {@code docs/ia-governance-contratos-provisorios.md}.
 *
 * @param courseId affected course or cohort.
 * @param courseStatus lifecycle status of the cohort.
 * @param startsAt start date published by the academic calendar; null when not decided yet.
 * @param titularDocenteId docente titular of the cohort; null when not assigned yet.
 */
@SuppressWarnings("PMD.CommentSize")
public record CourseProjectionRequest(
        @NotNull UUID courseId,
        @NotNull ProjectedCourseStatus courseStatus,
        Instant startsAt,
        UUID titularDocenteId) {

    /**
     * Maps the request to the projected calendar slice.
     *
     * @return the projection to store.
     */
    public CourseProjection toProjection() {
        return new CourseProjection(courseStatus, startsAt, titularDocenteId);
    }
}
