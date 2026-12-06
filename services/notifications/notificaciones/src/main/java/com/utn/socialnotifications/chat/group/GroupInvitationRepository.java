package com.utn.socialnotifications.chat.group;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Persistence for invitations to friend groups (HU-06 T03).
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public interface GroupInvitationRepository extends JpaRepository<GroupInvitation, UUID> {

    /**
     * Whether a person already has an open invitation to a group.
     *
     * @param channelId friend group.
     * @param inviteeId person invited.
     * @param status {@link GroupInvitationStatus#PENDING}.
     * @return true when one is waiting.
     */
    boolean existsByChannelIdAndInviteeIdAndStatus(UUID channelId, UUID inviteeId, GroupInvitationStatus status);

    /**
     * How many invitations of a group are waiting, so the group never exceeds its size.
     *
     * @param channelId friend group.
     * @param status {@link GroupInvitationStatus#PENDING}.
     * @return the count.
     */
    long countByChannelIdAndStatus(UUID channelId, GroupInvitationStatus status);

    /**
     * A person's invitations in one status, newest first.
     *
     * @param inviteeId person invited.
     * @param status status asked for.
     * @return the invitations.
     */
    List<GroupInvitation> findByInviteeIdAndStatusOrderByInvitedAtDesc(UUID inviteeId, GroupInvitationStatus status);

    /**
     * The open invitations of a group.
     *
     * @param channelId friend group.
     * @param status {@link GroupInvitationStatus#PENDING}.
     * @return the invitations.
     */
    List<GroupInvitation> findByChannelIdAndStatus(UUID channelId, GroupInvitationStatus status);
}
