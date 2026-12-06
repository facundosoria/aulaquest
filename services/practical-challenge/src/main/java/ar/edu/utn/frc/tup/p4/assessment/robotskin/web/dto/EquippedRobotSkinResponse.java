package ar.edu.utn.frc.tup.p4.assessment.robotskin.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Answer of the equip call.
 * @param equipped identifier of the skin the robot wears now
 */
@SuppressWarnings("PMD.CommentSize")
public record EquippedRobotSkinResponse(@JsonProperty("equipped") String equipped) {
}
