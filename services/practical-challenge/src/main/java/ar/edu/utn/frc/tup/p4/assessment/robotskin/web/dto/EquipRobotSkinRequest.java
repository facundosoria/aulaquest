package ar.edu.utn.frc.tup.p4.assessment.robotskin.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Body of the equip call.
 * @param skinId identifier of the skin to equip, for example {@code ROBOT_SKIN_GOLD}
 */
@SuppressWarnings("PMD.CommentSize")
public record EquipRobotSkinRequest(@JsonProperty("skin_id") String skinId) {
}
