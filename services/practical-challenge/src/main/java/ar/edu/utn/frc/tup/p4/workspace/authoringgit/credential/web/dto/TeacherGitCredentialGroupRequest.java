package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Request that creates or renames a credential group.
 *
 * @param name the trimmed group name
 */
public record TeacherGitCredentialGroupRequest(@JsonProperty("name") String name) {
}
