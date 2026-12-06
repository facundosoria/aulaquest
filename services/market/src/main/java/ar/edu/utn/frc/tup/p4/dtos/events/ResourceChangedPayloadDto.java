package ar.edu.utn.frc.tup.p4.dtos.events;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Payload of the data-less {@code RESOURCE_CHANGED} signal published to
 * {@code market.events} (tpi-market#445, tpi-notifications#467): it tells
 * the audience to reload the resource, without carrying its data.
 *
 * @param resource resource name, for example {@code market.chests}
 * @param scope flat map of string ids, {@code course_id} first
 * @param audience who receives it, for example {@code course_staff}
 */
@JsonPropertyOrder({"resource", "scope", "audience"})
public record ResourceChangedPayloadDto(
        @JsonProperty("resource")
        String resource,

        @JsonProperty("scope")
        Map<String, String> scope,

        @JsonProperty("audience")
        String audience
) {

    /** Event type of the envelope. */
    public static final String EVENT_TYPE = "RESOURCE_CHANGED";

    /** Active non-student members of the course cohort. */
    public static final String AUDIENCE_COURSE_STAFF = "course_staff";

    /** Scope key of the course cohort. */
    public static final String SCOPE_COURSE_ID = "course_id";

    /**
     * Requires every field and keeps an unmodifiable copy of the scope in
     * the caller's order.
     *
     * @throws NullPointerException when a field, a scope key or a value is null
     */
    @SuppressWarnings("PMD.UnusedAssignment")
    public ResourceChangedPayloadDto {
        Objects.requireNonNull(resource, "resource must not be null");
        Objects.requireNonNull(audience, "audience must not be null");
        Objects.requireNonNull(scope, "scope must not be null");
        Map<String, String> copy = new LinkedHashMap<>();
        scope.forEach((key, value) -> copy.put(Objects.requireNonNull(key, "scope key must not be null"),
                Objects.requireNonNull(value, "scope value must not be null")));
        scope = Collections.unmodifiableMap(copy);
    }

    /**
     * Builds a signal for the staff of a course about one entity of it.
     *
     * @param resource resource name, for example {@code market.chests}
     * @param courseId course cohort id
     * @param idKey scope key of the entity, for example {@code chest_id}
     * @param id identifier of the entity
     * @return the payload with {@code scope = {course_id, idKey}}
     */
    public static ResourceChangedPayloadDto forCourseStaff(String resource, String courseId, String idKey,
                                                           Object id) {
        Map<String, String> scope = new LinkedHashMap<>();
        scope.put(SCOPE_COURSE_ID, courseId);
        scope.put(idKey, Objects.requireNonNull(id, "id must not be null").toString());
        return new ResourceChangedPayloadDto(resource, scope, AUDIENCE_COURSE_STAFF);
    }
}
