package com.utn.socialnotifications.chat.directory.global;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.chat.live.UserPresenceStatus;
import com.utn.socialnotifications.chat.request.MessageRequestFolder;
import com.utn.socialnotifications.chat.request.MessageRequestStatus;
import java.util.UUID;

/**
 * One person of the global chat directory.
 *
 * @param userId user identifier.
 * @param firstNames given names, may be {@code null}.
 * @param lastNames family names, may be {@code null}.
 * @param fullName given and family names, may be {@code null}.
 * @param role {@code STUDENT} or {@code PROFESSOR}.
 * @param sharesCourse whether the caller and this person are active members of a common active course.
 * @param presence {@code ONLINE}, {@code OFFLINE}, or {@code UNKNOWN} when it could not be read.
 * @param conversationId direct room the caller already belongs to with this person, or {@code null}
 *                       when there is none yet.
 * @param requestStatus state of the request the caller sent this person ({@code PENDING},
 *                      {@code ACCEPTED} or {@code DECLINED}), or {@code null} when the caller sent none.
 * @param incomingRequestFolder folder of the request this person sent the caller that is waiting for an
 *                              answer ({@code INBOX} or {@code SPAM}), or {@code null} when there is none
 *                              the caller can see.
 */
@SuppressWarnings("PMD.CommentSize")
public record DirectoryPersonResponse(
        @JsonProperty("user_id") UUID userId,
        @JsonProperty("first_names") String firstNames,
        @JsonProperty("last_names") String lastNames,
        @JsonProperty("full_name") String fullName,
        @JsonProperty("role") String role,
        @JsonProperty("shares_course") boolean sharesCourse,
        @JsonProperty("presence") UserPresenceStatus presence,
        @JsonProperty("conversation_id") UUID conversationId,
        @JsonProperty("request_status") MessageRequestStatus requestStatus,
        @JsonProperty("incoming_request_folder") MessageRequestFolder incomingRequestFolder) {

    /**
     * Builds the entry of a stored person.
     *
     * @param person stored person.
     * @param sharesCourse whether the caller shares an active course with them.
     * @param presence their presence.
     * @param conversationId direct room the caller already has with them, or {@code null}.
     * @param requestStatus state of the request the caller sent them, or {@code null}.
     * @param incomingRequestFolder folder of the request they sent the caller, or {@code null}.
     * @return the entry.
     */
    static DirectoryPersonResponse of(final DirectoryPerson person, final boolean sharesCourse,
                                      final UserPresenceStatus presence, final UUID conversationId,
                                      final MessageRequestStatus requestStatus,
                                      final MessageRequestFolder incomingRequestFolder) {
        return new DirectoryPersonResponse(person.getUserId(), person.getFirstNames(), person.getLastNames(),
                person.fullName(), person.getRole(), sharesCourse, presence, conversationId, requestStatus,
                incomingRequestFolder);
    }
}
