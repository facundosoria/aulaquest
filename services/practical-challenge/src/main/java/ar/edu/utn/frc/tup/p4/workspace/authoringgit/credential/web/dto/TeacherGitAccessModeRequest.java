package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Request that reduces the access mode of an issued credential.
 *
 * @param accessMode the requested mode; only {@code READ_ONLY} is accepted
 */
public record TeacherGitAccessModeRequest(@JsonProperty("access_mode") String accessMode) {
}
