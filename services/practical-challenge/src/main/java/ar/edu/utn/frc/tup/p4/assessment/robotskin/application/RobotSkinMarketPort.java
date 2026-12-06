package ar.edu.utn.frc.tup.p4.assessment.robotskin.application;

import java.util.List;
import java.util.UUID;

/** Reads the robot skins a student owns in the Market service. */
@SuppressWarnings("PMD.CommentSize")
public interface RobotSkinMarketPort {

    /**
     * Lists the paid skins the student owns.
     * @param studentId the student of the session
     * @param organizationId the organization that owns the attempt
     * @return the identifiers of the owned skins, never including the free one
     * @throws RobotSkinUnavailableException when the Market cannot answer
     */
    List<String> owned(String studentId, UUID organizationId);
}
