package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto;

import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotBlank;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Request that issues a one-use teacher Git bootstrap. The additive optional
 * members bind the credential that the exchange will create: an optional live
 * group, an access mode and an immutable expiration selection.
 */
@NoArgsConstructor
public class TeacherGitBootstrapRequest {

    /** Maximum length of the device label column. */
    public static final int MAX_DEVICE_LABEL_LENGTH = 255;

    /** Label the professor gives the device. */
    @JsonProperty("device_label")
    @NotBlank
    private String deviceLabel;

    /** Optional live group the credential will join. */
    @JsonProperty("group_id")
    private UUID groupId;

    /** Requested access mode, never explicit null. */
    @JsonProperty("access_mode")
    private String accessMode;

    /** Requested immutable expiration union. */
    private TeacherGitExpirationRequest expiration;

    /** Whether {@code access_mode} was present. */
    @JsonIgnore
    @JsonProperty("access_mode_present")
    private boolean accessModePresent;

    /** Whether {@code expiration} was present. */
    @JsonIgnore
    @JsonProperty("expiration_present")
    private boolean expirationPresent;

    /** Members outside the creation contract. */
    private final Map<String, Object> unknown = new LinkedHashMap<>();

    /**
     * Returns the device label.
     * @return the label
     */
    @JsonProperty("device_label")
    public String getDeviceLabel() {
        return deviceLabel;
    }

    /**
     * Sets the device label.
     * @param value the label
     */
    @JsonProperty("device_label")
    public void setDeviceLabel(String value) {
        this.deviceLabel = value;
    }

    /**
     * Returns the optional group id.
     * @return the group id, or {@code null} when ungrouped
     */
    @JsonProperty("group_id")
    public UUID getGroupId() {
        return groupId;
    }

    /**
     * Sets the optional group id.
     * @param value the group id, or {@code null}
     */
    @JsonProperty("group_id")
    public void setGroupId(UUID value) {
        this.groupId = value;
    }

    /**
     * Returns the requested access mode.
     * @return the mode, or {@code null} when omitted
     */
    @JsonProperty("access_mode")
    public String getAccessMode() {
        return accessMode;
    }

    /**
     * Sets the requested access mode and records its presence.
     * @param value the mode, explicit null included
     */
    @JsonProperty("access_mode")
    public void setAccessMode(String value) {
        this.accessMode = value;
        this.accessModePresent = true;
    }

    /**
     * Returns the requested expiration.
     * @return the expiration, or {@code null} when omitted
     */
    @JsonProperty("expiration")
    public TeacherGitExpirationRequest getExpiration() {
        return expiration;
    }

    /**
     * Sets the requested expiration and records its presence.
     * @param value the expiration, explicit null included
     */
    @JsonProperty("expiration")
    public void setExpiration(TeacherGitExpirationRequest value) {
        this.expiration = value;
        this.expirationPresent = true;
    }

    /**
     * Captures a member outside the creation contract.
     * @param name the unknown member
     * @param value its value
     */
    @JsonAnySetter
    public void setUnknown(String name, Object value) {
        unknown.put(name, value);
    }

    /**
     * Tells whether the access mode was present.
     * @return {@code true} when present
     */
    public boolean hasAccessMode() {
        return accessModePresent;
    }

    /**
     * Tells whether the expiration was present.
     * @return {@code true} when present
     */
    public boolean hasExpiration() {
        return expirationPresent;
    }

    /**
     * Returns the members outside the creation contract.
     * @return the captured unknown members
     */
    public Map<String, Object> unknownMembers() {
        return unknown;
    }
}
