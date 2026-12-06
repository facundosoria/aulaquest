package ar.edu.utn.frc.tup.p4.dtos.external;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.UUID;

/**
 * Question to users-service about the device a student confirms attendance from
 * (POST /api/users/attendance/device-signals).
 *
 * @param studentId student who confirms
 * @param deviceId device id of the browser, null when the browser sent none
 * @param sessionId session of the student
 * @param otherStudentIdsInClass students who already confirmed in the same class
 * @param cohortStudentIds students of the cohort of the class, so users-service can tell whether the device
 *                         was used by any of them
 */
public record DeviceSignalsRequestDto(
        @JsonProperty("student_id") UUID studentId,
        @JsonProperty("device_id") String deviceId,
        @JsonProperty("session_id") String sessionId,
        @JsonProperty("other_student_ids_in_class") List<UUID> otherStudentIdsInClass,
        @JsonProperty("cohort_student_ids") List<UUID> cohortStudentIds) {
}
