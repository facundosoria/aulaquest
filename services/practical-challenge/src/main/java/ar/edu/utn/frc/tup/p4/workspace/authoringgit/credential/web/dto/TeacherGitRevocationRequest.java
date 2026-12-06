package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto;

import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Discriminated union of the bulk revocation selectors: {@code SELECTED} with
 * explicit ids, {@code GROUP} with a live group, or {@code ALL}. Members of
 * another variant are rejected.
 */
@NoArgsConstructor
public class TeacherGitRevocationRequest {

    /** Selected scope. */
    private String scope;

    /** Explicit credential ids of {@code SELECTED}. */
    @JsonProperty("authorization_ids")
    private List<UUID> authorizationIds;

    /** Live group id of {@code GROUP}. */
    @JsonProperty("group_id")
    private UUID groupId;

    /** Whether {@code authorization_ids} was present, explicit null included. */
    @JsonIgnore
    @JsonProperty("authorization_ids_present")
    private boolean authorizationIdsPresent;

    /** Whether {@code group_id} was present, explicit null included. */
    @JsonIgnore
    @JsonProperty("group_id_present")
    private boolean groupIdPresent;

    /** Members outside the selected variant. */
    private final Map<String, Object> unknown = new LinkedHashMap<>();

    /**
     * Returns the scope.
     * @return the scope
     */
    @JsonProperty("scope")
    public String getScope() {
        return scope;
    }

    /**
     * Sets the scope.
     * @param value the scope
     */
    @JsonProperty("scope")
    public void setScope(String value) {
        this.scope = value;
    }

    /**
     * Returns the selected ids.
     * @return the ids, or {@code null}
     */
    @JsonProperty("authorization_ids")
    public List<UUID> getAuthorizationIds() {
        return authorizationIds;
    }

    /**
     * Sets the selected ids.
     * @param value the ids
     */
    @JsonProperty("authorization_ids")
    public void setAuthorizationIds(List<UUID> value) {
        this.authorizationIds = value;
        this.authorizationIdsPresent = true;
    }

    /**
     * Returns the group id.
     * @return the group id, or {@code null}
     */
    @JsonProperty("group_id")
    public UUID getGroupId() {
        return groupId;
    }

    /**
     * Sets the group id.
     * @param value the group id
     */
    @JsonProperty("group_id")
    public void setGroupId(UUID value) {
        this.groupId = value;
        this.groupIdPresent = true;
    }

    /**
     * Tells whether {@code authorization_ids} was present, explicit null included.
     * @return {@code true} when present
     */
    public boolean hasAuthorizationIds() {
        return authorizationIdsPresent;
    }

    /**
     * Tells whether {@code group_id} was present, explicit null included.
     * @return {@code true} when present
     */
    public boolean hasGroupId() {
        return groupIdPresent;
    }

    /**
     * Captures a member outside the selected variant.
     * @param name the unknown member
     * @param value its value
     */
    @JsonAnySetter
    public void setUnknown(String name, Object value) {
        unknown.put(name, value);
    }

    /**
     * Returns the members outside the selected variant.
     * @return the captured unknown members
     */
    public Map<String, Object> unknownMembers() {
        return unknown;
    }
}
