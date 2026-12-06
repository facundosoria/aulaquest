package ar.edu.utn.frc.tup.p4.services;

import java.util.List;
import java.util.UUID;

/**
 * Ownership of the cosmetic robot skins of the practical challenge.
 */
public interface RobotSkinService {

    /**
     * Lists the paid skins a student owns: those of a confirmed order, in
     * any course of the organization, whatever the state of the course.
     *
     * @param organizationId organization of the student
     * @param studentId student
     * @return canonical ids of the owned skins, cheapest first
     */
    List<String> ownedSkins(UUID organizationId, String studentId);

    /**
     * Rejects buying a skin offer the student already owns or already has
     * in flight. Does nothing for a template that is not a skin.
     *
     * @param organizationId organization of the student
     * @param studentId student buying
     * @param templateId template of the offer being bought
     * @throws ar.edu.utn.frc.tup.p4.exceptions.RobotSkinAlreadyOwnedException
     *     when the skin is already owned or in flight
     */
    void requireNotOwnedNorInFlight(UUID organizationId, String studentId, String templateId);
}
