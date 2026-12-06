package com.utn.socialnotifications.chat.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.chat.conversation.CoursePhase;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;

/**
 * Course facts sent by the courses service. Chat does not own the roster.
 *
 * @param id course identifier.
 * @param phase current phase.
 * @param studentIds enrolled students.
 * @param teacherIds teachers of the course.
 */
public record CourseBody(
        @JsonProperty("id") @NotNull UUID id,
        @JsonProperty("phase") @NotNull CoursePhase phase,
        @JsonProperty("student_ids") List<@NotNull UUID> studentIds,
        @JsonProperty("teacher_ids") List<@NotNull UUID> teacherIds) {
}
