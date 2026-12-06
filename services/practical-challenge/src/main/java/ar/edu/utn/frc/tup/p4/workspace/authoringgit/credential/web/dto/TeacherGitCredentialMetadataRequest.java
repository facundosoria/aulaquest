package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto;

import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Metadata change of an issued credential. An omitted member stays unchanged;
 * an explicit {@code group_id:null} ungroups. Expiration is not editable and
 * any unknown member, including expiration members, is rejected atomically.
 */
@NoArgsConstructor
public class TeacherGitCredentialMetadataRequest {

    /** New device label, or {@code null} when omitted. */
    @JsonProperty("device_label")
    private String deviceLabel;

    /** New group id, or {@code null} to ungroup. */
    @JsonProperty("group_id")
    private UUID groupId;

    /** Whether the label member was present in the request. */
    @JsonIgnore
    @JsonProperty("device_label_present")
    private boolean deviceLabelPresent;

    /** Whether the group member was present in the request. */
    @JsonIgnore
    @JsonProperty("group_id_present")
    private boolean groupIdPresent;

    /** Members outside the editable metadata, rejected atomically. */
    private final Map<String, Object> unknown = new LinkedHashMap<>();

    /**
     * Returns the new label.
     * @return the label, or {@code null}
     */
    @JsonProperty("device_label")
    public String getDeviceLabel() {
        return deviceLabel;
    }

    /**
     * Sets the new label and records its presence.
     * @param value the label
     */
    @JsonProperty("device_label")
    public void setDeviceLabel(String value) {
        this.deviceLabel = value;
        this.deviceLabelPresent = true;
    }

    /**
     * Returns the new group id.
     * @return the group id, or {@code null}
     */
    @JsonProperty("group_id")
    public UUID getGroupId() {
        return groupId;
    }

    /**
     * Sets the new group id and records its presence, explicit null included.
     * @param value the group id, or {@code null} to ungroup
     */
    @JsonProperty("group_id")
    public void setGroupId(UUID value) {
        this.groupId = value;
        this.groupIdPresent = true;
    }

    /**
     * Captures a member outside the editable metadata.
     * @param name the unknown member
     * @param value its value
     */
    @JsonAnySetter
    public void setUnknown(String name, Object value) {
        unknown.put(name, value);
    }

    /**
     * Tells whether the label was present.
     * @return {@code true} when present
     */
    public boolean hasDeviceLabel() {
        return deviceLabelPresent;
    }

    /**
     * Tells whether the group member was present, explicit null included.
     * @return {@code true} when present
     */
    public boolean hasGroupId() {
        return groupIdPresent;
    }

    /**
     * Returns the members outside the editable metadata.
     * @return the captured unknown members
     */
    public Map<String, Object> unknownMembers() {
        return unknown;
    }
}
