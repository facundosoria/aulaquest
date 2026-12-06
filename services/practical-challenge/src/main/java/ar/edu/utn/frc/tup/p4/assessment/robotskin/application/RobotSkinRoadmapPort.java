package ar.edu.utn.frc.tup.p4.assessment.robotskin.application;

import java.util.UUID;

/** Reads and changes the equipped robot skin of a student in the Roadmap service. */
@SuppressWarnings("PMD.CommentSize")
public interface RobotSkinRoadmapPort {

    /**
     * Reads the skin the student has equipped.
     * @param studentId the student of the session
     * @param organizationId the organization that owns the attempt
     * @return the equipped skin identifier as the Roadmap stores it
     * @throws RobotSkinUnavailableException when the Roadmap cannot answer
     */
    String equipped(String studentId, UUID organizationId);

    /**
     * Equips a skin; the Roadmap checks the ownership against the Market.
     * @param studentId the student of the session
     * @param organizationId the organization that owns the attempt
     * @param skin the skin to equip
     * @throws RobotSkinNotOwnedException when the student does not own the skin
     * @throws UnknownRobotSkinException when the Roadmap rejects the identifier
     * @throws RobotSkinUnavailableException when the Roadmap or the Market cannot answer
     */
    void equip(String studentId, UUID organizationId, RobotSkin skin);
}
