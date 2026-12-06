package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantDto;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * Adapter extracting profile fields from raw map responses.
 */
@Component
@NoArgsConstructor
public class UserProfileMapAdapter {

    /**
     * Enriches participant DTO fields from an external profile map.
     *
     * @param dto participant DTO
     * @param map raw profile map
     */
    public void enrichFromMap(CohortParticipantDto dto, Map<?, ?> map) {
        if (dto == null || map == null) {
            return;
        }
        enrichNames(dto, map);
        enrichEmail(dto, map);
        enrichLastConnection(dto, map);
    }

    private void enrichNames(CohortParticipantDto dto, Map<?, ?> map) {
        String first = getString(map, "firstName", "first_name", "firstNames", "first_names");
        if (first != null) {
            dto.setFirstName(first);
        }
        String last = getString(map, "lastName", "last_name", "lastNames", "last_names");
        if (last != null) {
            dto.setLastName(last);
        }
        String full = getString(map, "fullName", "full_name", "fullNames", "full_names");
        applyFullName(dto, full);
    }

    private String getString(Map<?, ?> map, String... keys) {
        for (String key : keys) {
            Object val = map.get(key);
            if (val != null) {
                return val.toString();
            }
        }
        return null;
    }

    private void applyFullName(CohortParticipantDto dto, String fullName) {
        if (fullName != null && !fullName.isBlank()) {
            dto.setFullName(fullName);
            return;
        }
        String first = dto.getFirstName() != null ? dto.getFirstName() : "";
        String last = dto.getLastName() != null ? dto.getLastName() : "";
        String full = (first + " " + last).trim();
        dto.setFullName(full.isEmpty() ? null : full);
    }

    private void enrichEmail(CohortParticipantDto dto, Map<?, ?> map) {
        String email = getString(map, "email", "institutional_email", "institutionalEmail");
        if (email != null && !email.isBlank()) {
            dto.setEmail(email);
        }
    }

    private void enrichLastConnection(CohortParticipantDto dto, Map<?, ?> map) {
        String lastLogin = getString(map, "last_login_at", "lastLogin", "lastLoginDatetime",
                "last_connection_datetime", "lastConnectionDatetime");
        if (lastLogin != null && !lastLogin.isBlank()) {
            dto.setLastConnectionDatetime(OffsetDateTime.parse(lastLogin));
        }
    }
}
