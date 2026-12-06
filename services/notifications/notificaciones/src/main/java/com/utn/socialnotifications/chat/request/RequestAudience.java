package com.utn.socialnotifications.chat.request;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.directory.UserNotFoundException;
import com.utn.socialnotifications.chat.directory.global.DirectoryPerson;
import com.utn.socialnotifications.chat.directory.global.DirectoryPersonRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Who a message request is between: who can be written to, their name and role, and whether the
 * pair shares a course, which decides inbox or spam.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class RequestAudience {

    /** Role name of a professor in the directory. */
    private static final String PROFESSOR = "PROFESSOR";

    /** Global directory. */
    private final DirectoryPersonRepository people;

    /** Course memberships. */
    private final CourseMembershipProjectionRepository memberships;

    /**
     * Creates the audience.
     *
     * @param directory global directory.
     * @param courseMemberships course memberships.
     */
    public RequestAudience(final DirectoryPersonRepository directory,
                           final CourseMembershipProjectionRepository courseMemberships) {
        this.people = directory;
        this.memberships = courseMemberships;
    }

    /**
     * Requires somebody to be an active student or professor of the directory.
     *
     * @param userId person written to.
     * @throws UserNotFoundException otherwise, the same for an admin, an inactive or an unknown account.
     */
    public void requireListed(final UUID userId) {
        if (people.findListedIds(List.of(userId)).isEmpty()) {
            throw new UserNotFoundException();
        }
    }

    /**
     * Decides where the recipient finds a request.
     *
     * @param requesterId person who writes.
     * @param recipientId person asked to accept.
     * @return inbox when they share an active course, spam otherwise.
     */
    public MessageRequestFolder folderOf(final UUID requesterId, final UUID recipientId) {
        return memberships.findVisiblePeerIds(requesterId, List.of(recipientId)).isEmpty()
                ? MessageRequestFolder.SPAM : MessageRequestFolder.INBOX;
    }

    /**
     * Visible names of the active courses the pair shares.
     *
     * @param requesterId person who writes.
     * @param recipientId person asked to accept.
     * @return course names, empty when they share none.
     */
    public List<String> sharedCourseNames(final UUID requesterId, final UUID recipientId) {
        return memberships.findSharedActiveCourses(recipientId, List.of(requesterId)).stream()
                .map(SharedCourseResponse::from)
                .map(SharedCourseResponse::name)
                .filter(name -> name != null && !name.isBlank())
                .toList();
    }

    /**
     * Full name of somebody.
     *
     * @param userId person.
     * @return their name, or {@code null} when the directory does not have it.
     */
    public String nameOf(final UUID userId) {
        return people.findById(userId).map(DirectoryPerson::fullName).orElse(null);
    }

    /**
     * Role somebody holds in the chat.
     *
     * @param userId person.
     * @return professor or student, student when the directory does not know them.
     */
    public ParticipantRole roleOf(final UUID userId) {
        return people.findById(userId)
                .filter(person -> PROFESSOR.equals(person.getRole()))
                .map(person -> ParticipantRole.PROFESSOR)
                .orElse(ParticipantRole.STUDENT);
    }
}
