package ar.edu.utn.frc.tup.p4.reporting.services.ingestion;

import ar.edu.utn.frc.tup.p4.reporting.dtos.events.SurveySummaryClosedPayload;
import ar.edu.utn.frc.tup.p4.reporting.dtos.events.SurveySummaryCsatPayload;
import ar.edu.utn.frc.tup.p4.reporting.dtos.events.SurveySummaryNpsPayload;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.NpsCounts;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.SurveyCsatCounts;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Parses {@code SURVEY_SUMMARY_CLOSED} payload into normalized aggregate.
 * Enforces RF-ENC-04 anonymity invariants and rule A7.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CognitiveComplexity", "PMD.GodClass", "PMD.CommentSize"})
public class SurveySummaryClosedParser {

    /** Maximum allowed characters for courseId. */
    public static final int MAX_COURSE_ID_LENGTH = 64;

    /** Marker course id forbidden by DB constraint. */
    public static final String ALL_COURSES_SCOPE_MARKER = "ALL";

    /** Fragments of field names forbidden by privacy rule A7 and RF-ENC-04. */
    private static final List<String> FORBIDDEN_FRAGMENTS = List.of(
            "author", "autor", "teacher", "professor", "docente", "profesor",
            "date", "fecha", "time", "hora", "timestamp", "created", "updated",
            "submitted_at", "submittedat", "user", "respondent"
    );

    /** Lowest CSAT rating stars. */
    private static final int MIN_CSAT_STAR = 1;

    /** Highest CSAT rating stars. */
    private static final int MAX_CSAT_STAR = 5;

    /** Lowest NPS score. */
    private static final int MIN_NPS_SCORE = 1;

    /** Highest NPS score. */
    private static final int MAX_NPS_SCORE = 10;

    /** One star index. */
    private static final int STAR_ONE = 1;

    /** Two stars index. */
    private static final int STAR_TWO = 2;

    /** Three stars index. */
    private static final int STAR_THREE = 3;

    /** Four stars index. */
    private static final int STAR_FOUR = 4;

    /** Five stars index. */
    private static final int STAR_FIVE = 5;

    /** Score 1 index. */
    private static final int SCORE_ONE = 1;

    /** Score 2 index. */
    private static final int SCORE_TWO = 2;

    /** Score 3 index. */
    private static final int SCORE_THREE = 3;

    /** Score 4 index. */
    private static final int SCORE_FOUR = 4;

    /** Score 5 index. */
    private static final int SCORE_FIVE = 5;

    /** Score 6 index. */
    private static final int SCORE_SIX = 6;

    /** Score 7 index. */
    private static final int SCORE_SEVEN = 7;

    /** Score 8 index. */
    private static final int SCORE_EIGHT = 8;

    /** Score 9 index. */
    private static final int SCORE_NINE = 9;

    /** Score 10 index. */
    private static final int SCORE_TEN = 10;

    /** JSON mapper used to convert payload node. */
    private final ObjectMapper objectMapper;

    /**
     * Parses the closed survey payload.
     *
     * @param payload raw payload JSON node
     * @return parsed summary or empty if invalid or violates privacy invariants
     */
    public Optional<SurveySummaryClosed> parse(JsonNode payload) {
        if (payload == null || payload.isNull()) {
            return Optional.empty();
        }

        if (hasForbiddenField(payload)) {
            log.warn("SURVEY_SUMMARY_CLOSED payload contains identifying or temporal field violating A7; sending to DLT");
            return Optional.empty();
        }

        SurveySummaryClosedPayload dto;
        try {
            dto = objectMapper.convertValue(payload, SurveySummaryClosedPayload.class);
        } catch (IllegalArgumentException e) {
            log.debug("Failed to deserialize SURVEY_SUMMARY_CLOSED payload: {}", e.getMessage());
            return Optional.empty();
        }

        if (dto == null || dto.getCourseId() == null || dto.getCourseId().isBlank()) {
            log.debug("SURVEY_SUMMARY_CLOSED payload missing courseId");
            return Optional.empty();
        }

        String courseId = dto.getCourseId().trim();
        if (ALL_COURSES_SCOPE_MARKER.equalsIgnoreCase(courseId) || courseId.length() > MAX_COURSE_ID_LENGTH) {
            log.debug("SURVEY_SUMMARY_CLOSED payload has invalid courseId: {}", courseId);
            return Optional.empty();
        }

        if (dto.getEligibleStudents() != null && dto.getEligibleStudents() < 0) {
            log.debug("Negative eligibleStudents in SURVEY_SUMMARY_CLOSED");
            return Optional.empty();
        }

        // PAR-18 is measured on people (R3): without submissions the sample would fall back to star answers.
        if (dto.getSubmissions() == null || dto.getSubmissions() < 0) {
            log.debug("Missing or negative submissions in SURVEY_SUMMARY_CLOSED");
            return Optional.empty();
        }

        if (dto.getEligibleStudents() != null && dto.getSubmissions() > dto.getEligibleStudents()) {
            log.debug("More submissions than eligible students in SURVEY_SUMMARY_CLOSED");
            return Optional.empty();
        }

        SurveyCsatCounts csatCounts = null;
        if (dto.getCsat() != null) {
            csatCounts = parseCsat(dto.getCsat());
            if (csatCounts == null) {
                return Optional.empty();
            }
        }

        NpsCounts npsCounts = null;
        if (dto.getNps() != null) {
            npsCounts = parseNps(dto.getNps());
            // NPS is one question: nobody answers it twice.
            if (npsCounts == null || npsCounts.responses() > dto.getSubmissions()) {
                return Optional.empty();
            }
        }

        return Optional.of(new SurveySummaryClosed(courseId, null, dto.getEligibleStudents(),
                dto.getSubmissions(), csatCounts, npsCounts));
    }

    private boolean hasForbiddenField(JsonNode node) {
        if (node == null || !node.isContainerNode()) {
            return false;
        }
        if (node.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                String fieldName = entry.getKey().toLowerCase(Locale.ROOT);
                for (String forbidden : FORBIDDEN_FRAGMENTS) {
                    if (fieldName.contains(forbidden)) {
                        return true;
                    }
                }
                if (hasForbiddenField(entry.getValue())) {
                    return true;
                }
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                if (hasForbiddenField(child)) {
                    return true;
                }
            }
        }
        return false;
    }

    private SurveyCsatCounts parseCsat(SurveySummaryCsatPayload csat) {
        int abstentions = 0;
        if (csat.getAbstentions() != null) {
            if (csat.getAbstentions() < 0) {
                return null;
            }
            abstentions = csat.getAbstentions();
        }

        int[] stars = new int[MAX_CSAT_STAR + 1];
        if (csat.getDistribution() != null) {
            for (Map.Entry<String, Integer> entry : csat.getDistribution().entrySet()) {
                try {
                    int star = Integer.parseInt(entry.getKey().trim());
                    if (star < MIN_CSAT_STAR || star > MAX_CSAT_STAR) {
                        return null;
                    }
                    int count = entry.getValue() != null ? entry.getValue() : 0;
                    if (count < 0) {
                        return null;
                    }
                    stars[star] = count;
                } catch (NumberFormatException e) {
                    return null;
                }
            }
        }

        return new SurveyCsatCounts(stars[STAR_ONE], stars[STAR_TWO], stars[STAR_THREE], stars[STAR_FOUR], stars[STAR_FIVE], abstentions);
    }

    private NpsCounts parseNps(SurveySummaryNpsPayload nps) {
        int[] scores = new int[MAX_NPS_SCORE + 1];
        if (nps.getDistribution() != null) {
            for (Map.Entry<String, Integer> entry : nps.getDistribution().entrySet()) {
                try {
                    int score = Integer.parseInt(entry.getKey().trim());
                    if (score < MIN_NPS_SCORE || score > MAX_NPS_SCORE) {
                        return null;
                    }
                    int count = entry.getValue() != null ? entry.getValue() : 0;
                    if (count < 0) {
                        return null;
                    }
                    scores[score] = count;
                } catch (NumberFormatException e) {
                    return null;
                }
            }
        }

        return new NpsCounts(scores[SCORE_ONE], scores[SCORE_TWO], scores[SCORE_THREE], scores[SCORE_FOUR], scores[SCORE_FIVE],
                scores[SCORE_SIX], scores[SCORE_SEVEN], scores[SCORE_EIGHT], scores[SCORE_NINE], scores[SCORE_TEN]);
    }
}
