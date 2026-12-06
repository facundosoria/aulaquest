package ar.edu.utn.frc.tup.p4.dtos.external;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * What users-service knows about the device of a student, relative to the current session of
 * that student: a pair created by that same login does not count as known.
 *
 * @param knownDevicesCount devices of the student known before the current session
 * @param deviceKnownForStudent whether the presented device was among them
 * @param deviceUsedByOtherStudentIds other users who logged in from the presented device
 * @param deviceSharedInClassWith students of the class list who logged in from the presented device
 * @param deviceUsedByCohortStudent whether a student of the cohort list logged in from the presented device
 * @param sessionStartedAt when the current session began, null when unknown
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record DeviceSignalsResponseDto(
        @JsonProperty("known_devices_count") int knownDevicesCount,
        @JsonProperty("device_known_for_student") boolean deviceKnownForStudent,
        @JsonProperty("device_used_by_other_student_ids") List<UUID> deviceUsedByOtherStudentIds,
        @JsonProperty("device_shared_in_class_with") List<UUID> deviceSharedInClassWith,
        @JsonProperty("device_used_by_cohort_student") boolean deviceUsedByCohortStudent,
        @JsonProperty("session_started_at") Instant sessionStartedAt) {

    /**
     * Same signals with the lists never null.
     *
     * @return this response, with empty lists instead of null
     */
    public DeviceSignalsResponseDto normalized() {
        return new DeviceSignalsResponseDto(knownDevicesCount, deviceKnownForStudent,
                deviceUsedByOtherStudentIds == null ? List.of() : deviceUsedByOtherStudentIds,
                deviceSharedInClassWith == null ? List.of() : deviceSharedInClassWith,
                deviceUsedByCohortStudent, sessionStartedAt);
    }
}
