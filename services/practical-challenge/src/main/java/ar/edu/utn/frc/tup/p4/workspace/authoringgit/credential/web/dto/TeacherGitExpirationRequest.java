package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto;

import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Strict expiration union of credential issuance. Exactly one variant is
 * allowed: {@code DAYS} with a preset, {@code DATE} with a local date and IANA
 * zone, or {@code NEVER} with no sibling.
 */
@NoArgsConstructor
public class TeacherGitExpirationRequest {

    /** Requested variant. */
    private String mode;

    /** Preset duration of {@code DAYS}. */
    private Integer days;

    /** Strict ISO date of {@code DATE}. */
    @JsonProperty("expires_on")
    private String expiresOn;

    /** IANA zone id of {@code DATE}. */
    @JsonProperty("time_zone")
    private String timeZone;

    /** Whether {@code days} was present, explicit null included. */
    @JsonIgnore
    @JsonProperty("days_present")
    private boolean daysPresent;

    /** Whether {@code expires_on} was present, explicit null included. */
    @JsonIgnore
    @JsonProperty("expires_on_present")
    private boolean expiresOnPresent;

    /** Whether {@code time_zone} was present, explicit null included. */
    @JsonIgnore
    @JsonProperty("time_zone_present")
    private boolean timeZonePresent;

    /** Members outside the union, rejected by the resolver. */
    private final Map<String, Object> unknown = new LinkedHashMap<>();

    /**
     * Returns the requested variant.
     * @return the variant
     */
    @JsonProperty("mode")
    public String getMode() {
        return mode;
    }

    /**
     * Sets the requested variant.
     * @param value the variant
     */
    @JsonProperty("mode")
    public void setMode(String value) {
        this.mode = value;
    }

    /**
     * Returns the preset days.
     * @return the days, or {@code null}
     */
    @JsonProperty("days")
    public Integer getDays() {
        return days;
    }

    /**
     * Sets the preset days.
     * @param value the days
     */
    @JsonProperty("days")
    public void setDays(Integer value) {
        this.days = value;
        this.daysPresent = true;
    }

    /**
     * Returns the local calendar date.
     * @return the ISO date, or {@code null}
     */
    @JsonProperty("expires_on")
    public String getExpiresOn() {
        return expiresOn;
    }

    /**
     * Sets the local calendar date.
     * @param value the ISO date
     */
    @JsonProperty("expires_on")
    public void setExpiresOn(String value) {
        this.expiresOn = value;
        this.expiresOnPresent = true;
    }

    /**
     * Returns the IANA zone.
     * @return the zone id, or {@code null}
     */
    @JsonProperty("time_zone")
    public String getTimeZone() {
        return timeZone;
    }

    /**
     * Sets the IANA zone.
     * @param value the zone id
     */
    @JsonProperty("time_zone")
    public void setTimeZone(String value) {
        this.timeZone = value;
        this.timeZonePresent = true;
    }

    /**
     * Tells whether {@code days} was present, explicit null included.
     * @return {@code true} when present
     */
    public boolean hasDays() {
        return daysPresent;
    }

    /**
     * Tells whether {@code expires_on} was present, explicit null included.
     * @return {@code true} when present
     */
    public boolean hasExpiresOn() {
        return expiresOnPresent;
    }

    /**
     * Tells whether {@code time_zone} was present, explicit null included.
     * @return {@code true} when present
     */
    public boolean hasTimeZone() {
        return timeZonePresent;
    }

    /**
     * Captures a member outside the union so it is rejected explicitly.
     * @param name the unknown member
     * @param value its value
     */
    @JsonAnySetter
    public void setUnknown(String name, Object value) {
        unknown.put(name, value);
    }

    /**
     * Returns the members outside the union.
     * @return the captured unknown members
     */
    public Map<String, Object> unknownMembers() {
        return unknown;
    }
}
