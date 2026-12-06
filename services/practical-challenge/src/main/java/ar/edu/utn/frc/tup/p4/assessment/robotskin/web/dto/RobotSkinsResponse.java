package ar.edu.utn.frc.tup.p4.assessment.robotskin.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Skins of the session student.
 * @param equipped identifier of the skin the robot wears now
 * @param owned identifiers of the paid skins the student owns
 * @param free identifier of the free skin, sent as {@code default}
 */
@SuppressWarnings("PMD.CommentSize")
public record RobotSkinsResponse(@JsonProperty("equipped") String equipped,
        @JsonProperty("owned") List<String> owned, @JsonProperty("default") String free) {
}
