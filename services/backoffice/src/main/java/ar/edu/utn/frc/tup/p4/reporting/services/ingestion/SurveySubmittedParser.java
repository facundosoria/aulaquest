package ar.edu.utn.frc.tup.p4.reporting.services.ingestion;

import ar.edu.utn.frc.tup.p4.reporting.dtos.events.SurveySubmittedPayload;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyDimension;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Parses proposed {@code SURVEY_SUBMITTED} payload into normalized answer.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SurveySubmittedParser {

    /** Minimum allowed star rating. */
    public static final int MIN_STARS = 1;

    /** Maximum allowed star rating. */
    public static final int MAX_STARS = 5;

    /** Maximum allowed characters for courseId. */
    public static final int MAX_COURSE_ID_LENGTH = 64;

    /** Marker course id forbidden by DB constraint. */
    public static final String ALL_COURSES_SCOPE_MARKER = "ALL";

    /** JSON mapper used to convert payload node into DTO. */
    private final ObjectMapper objectMapper;

    /**
     * Reads a survey answer, or empty when payload cannot be used.
     * Discards invalid ratings outside 1..5 without abstention.
     *
     * @param payload raw payload of the event
     * @return parsed answer, or empty when incomplete or invalid
     */
    public Optional<SurveyAnswered> parse(JsonNode payload) {
        if (payload == null || payload.isNull()) {
            return Optional.empty();
        }
        JsonNode starsNode = payload.get("stars");
        if (starsNode != null && !starsNode.isNull() && !starsNode.isInt()) {
            log.debug("SURVEY_SUBMITTED payload has non-integer stars value");
            return Optional.empty();
        }
        SurveySubmittedPayload dto;
        try {
            dto = objectMapper.convertValue(payload, SurveySubmittedPayload.class);
        } catch (IllegalArgumentException e) {
            log.debug("Failed to convert SURVEY_SUBMITTED payload: {}", e.getMessage());
            return Optional.empty();
        }
        if (dto == null || dto.getCourseId() == null || dto.getCourseId().isBlank()
                || dto.getDimension() == null || dto.getDimension().isBlank()) {
            log.debug("SURVEY_SUBMITTED payload missing mandatory courseId or dimension");
            return Optional.empty();
        }
        String courseId = dto.getCourseId().trim();
        if (ALL_COURSES_SCOPE_MARKER.equalsIgnoreCase(courseId) || courseId.length() > MAX_COURSE_ID_LENGTH) {
            log.debug("SURVEY_SUBMITTED payload has invalid courseId: {}", courseId);
            return Optional.empty();
        }
        SurveyDimension dimension = toDimension(dto.getDimension());
        if (dimension == null) {
            log.debug("SURVEY_SUBMITTED payload has unknown dimension: {}", dto.getDimension());
            return Optional.empty();
        }

        if (Boolean.TRUE.equals(dto.getAbstention())) {
            return Optional.of(new SurveyAnswered(courseId, dimension, 0, true));
        }

        Integer rawStars = dto.getStars();
        if (rawStars == null || rawStars < MIN_STARS || rawStars > MAX_STARS) {
            log.debug("SURVEY_SUBMITTED payload has invalid stars ({}): discarding event", rawStars);
            return Optional.empty();
        }

        return Optional.of(new SurveyAnswered(courseId, dimension, rawStars, false));
    }

    private SurveyDimension toDimension(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        for (SurveyDimension value : SurveyDimension.values()) {
            if (value.name().equalsIgnoreCase(raw.trim())) {
                return value;
            }
        }
        return null;
    }
}
