package ar.edu.utn.frc.tup.p4.assessment.robotskin.application;

import java.util.List;

/**
 * What the desktop shows in its skin picker.
 * @param equipped the skin the robot wears now
 * @param owned the paid skins the student owns
 * @param defaultSkin the free skin
 */
@SuppressWarnings("PMD.CommentSize")
public record RobotSkinSelection(RobotSkin equipped, List<RobotSkin> owned, RobotSkin defaultSkin) {
}
