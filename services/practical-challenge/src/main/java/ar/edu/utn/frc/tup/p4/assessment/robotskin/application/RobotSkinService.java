package ar.edu.utn.frc.tup.p4.assessment.robotskin.application;

import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.config.PersistedOrganizationLookup;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Bridge between the desktop app and the skins of the robot. The student and the organization come
 * from the authenticated session, never from the request. Nothing is persisted here: the Roadmap
 * keeps the equipped skin and the Market the ownership.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
public class RobotSkinService {

    /** Equipped skin source and writer. */
    private final RobotSkinRoadmapPort roadmap;

    /** Ownership source. */
    private final RobotSkinMarketPort market;

    /** Persisted owner of the attempt. */
    private final PersistedOrganizationLookup organizations;

    /**
     * Creates the service.
     * @param roadmapPort Roadmap client
     * @param marketPort Market client
     * @param organizationLookup persisted organization of the attempt
     */
    public RobotSkinService(RobotSkinRoadmapPort roadmapPort, RobotSkinMarketPort marketPort,
            PersistedOrganizationLookup organizationLookup) {
        this.roadmap = roadmapPort;
        this.market = marketPort;
        this.organizations = organizationLookup;
    }

    /**
     * Reads the equipped and owned skins of the student of the session. A skin that is equipped but no
     * longer owned is shown as the default one, without writing anything.
     * @param principal the authenticated session
     * @return the selection to show
     */
    public RobotSkinSelection selection(SessionPrincipal principal) {
        UUID organizationId = organizationOf(principal);
        List<RobotSkin> owned = ownedSkins(principal.studentId(), organizationId);
        RobotSkin equipped = RobotSkin.find(roadmap.equipped(principal.studentId(), organizationId))
                .filter(skin -> !skin.isPaid() || owned.contains(skin))
                .orElse(RobotSkin.ROBOT_SKIN_BLUE);
        return new RobotSkinSelection(equipped, owned, RobotSkin.ROBOT_SKIN_BLUE);
    }

    /**
     * Equips a skin for the student of the session; the Roadmap validates the ownership.
     * @param principal the authenticated session
     * @param skinId the requested skin identifier
     * @return the skin now equipped
     * @throws UnknownRobotSkinException when the identifier is not a known skin
     */
    public RobotSkin equip(SessionPrincipal principal, String skinId) {
        RobotSkin skin = RobotSkin.find(skinId).orElseThrow(UnknownRobotSkinException::new);
        roadmap.equip(principal.studentId(), organizationOf(principal), skin);
        return skin;
    }

    private List<RobotSkin> ownedSkins(String studentId, UUID organizationId) {
        return market.owned(studentId, organizationId).stream()
                .map(RobotSkin::find)
                .flatMap(Optional::stream)
                .filter(RobotSkin::isPaid)
                .distinct()
                .toList();
    }

    private UUID organizationOf(SessionPrincipal principal) {
        return organizations.ofAttempt(principal.attemptId()).orElseThrow(
                () -> new RobotSkinUnavailableException("The organization of the attempt is unknown", null));
    }
}
