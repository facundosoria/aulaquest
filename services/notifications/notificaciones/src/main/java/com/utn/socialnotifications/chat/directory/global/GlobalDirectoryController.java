package com.utn.socialnotifications.chat.directory.global;

import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Global chat directory: the list the chat screen shows, with the "Todos" chip, one chip per course
 * and the search by name.
 *
 * <p>Only students and professors talk in the chat, so only they may browse it (the list and the
 * course chips) and only they are listed. Anyone signed in may name people with {@code /people}:
 * administrators read the support conversations and the bell too. A refused role gets the
 * {@code NOTIFICATIONS_CHAT_DIRECTORY_PARTICIPANTS_ONLY} problem from
 * {@link GlobalDirectoryExceptionHandler}. The caller comes from the gateway identity header.</p>
 */
@RestController
@RequestMapping("${app.chat.api-path:/api/notifications/chat}/directory")
@SuppressWarnings("PMD.CommentSize")
public class GlobalDirectoryController {

    /** Student role, as the gateway sends it. */
    static final String STUDENT = "STUDENT";

    /** Professor role, as the gateway sends it. */
    static final String PROFESSOR = "PROFESSOR";

    /** Roles that browse the directory, as the gateway sends them. */
    static final List<String> PARTICIPANT_ROLES = List.of(STUDENT, PROFESSOR);

    /** Method security rule of the browsing endpoints; keep it in step with {@link #PARTICIPANT_ROLES}. */
    private static final String PARTICIPANTS = "hasAnyRole('STUDENT', 'PROFESSOR')";

    /** Default page size. */
    static final int DEFAULT_PAGE_SIZE = 20;

    /** Largest page a caller may ask for. */
    static final int MAX_PAGE_SIZE = 50;

    /** Longest search term accepted. */
    static final int MAX_TERM_LENGTH = 100;

    /** Directory use cases. */
    private final GlobalDirectoryService directory;

    /**
     * Creates the controller.
     *
     * @param service directory use cases.
     */
    public GlobalDirectoryController(final GlobalDirectoryService service) {
        this.directory = service;
    }

    /**
     * Lists students and professors, the caller excluded.
     *
     * @param userId caller, from the gateway header.
     * @param scope {@code all} (every person) or {@code course} (the members of {@code course_id}).
     * @param courseId course to narrow to; required with {@code scope=course}.
     * @param q search by name, in any order and without accents; blank lists everybody.
     * @param page zero-based page index.
     * @param size page size, at most {@value #MAX_PAGE_SIZE}.
     * @return one page of people, ordered by family and given names.
     */
    @GetMapping
    @RequirePermission(value = "notifications.participant-directory.read", legacyRoles = {STUDENT, PROFESSOR})
    @PreAuthorize(PARTICIPANTS)
    @SuppressWarnings("checkstyle:ParameterNumber")
    public DirectoryPersonPage list(
            @RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
            @RequestParam(name = "scope", defaultValue = "all") final String scope,
            @RequestParam(name = "course_id", required = false) final UUID courseId,
            @RequestParam(name = "q", required = false) final String q,
            @RequestParam(name = "page", defaultValue = "0") final int page,
            @RequestParam(name = "size", defaultValue = "" + DEFAULT_PAGE_SIZE) final int size) {
        return directory.list(userId, course(scope, courseId), term(q), Math.max(0, page),
                Math.max(1, Math.min(size, MAX_PAGE_SIZE)));
    }

    /**
     * Names and roles of some people, so the chat and the bell can say who wrote. Students may not
     * read profiles from the users service, so the chat answers from its own directory. Open to every
     * signed-in role, administrators included: they also see chats and the bell, and only names and
     * roles go out.
     *
     * @param userId caller, from the gateway header; only someone signed in may ask.
     * @param ids people to name, comma separated, at most {@value #MAX_PAGE_SIZE}.
     * @return the ones the directory knows, in the order asked.
     */
    @GetMapping("/people")
    @RequirePermission(value = "notifications.chat-directory.read",
            legacyRoles = {"ADMIN", "GESTOR", PROFESSOR, STUDENT, "TEACHER"})
    @PreAuthorize("isAuthenticated()")
    public List<DirectoryNameResponse> names(@RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
                                             @RequestParam(name = "ids") final List<UUID> ids) {
        if (ids.size() > MAX_PAGE_SIZE) {
            throw new InvalidChatRequestException("ids", NotificationsErrorCode.VALIDATION_TOO_LONG,
                    Map.of("max", MAX_PAGE_SIZE), "Field 'ids' holds too many people.");
        }
        return directory.names(ids);
    }

    /**
     * Lists the caller's active courses, for the filter chips.
     *
     * @param userId caller, from the gateway header.
     * @return the courses, by name.
     */
    @GetMapping("/courses")
    @RequirePermission(value = "notifications.participant-directory.read", legacyRoles = {STUDENT, PROFESSOR})
    @PreAuthorize(PARTICIPANTS)
    public List<DirectoryCourseResponse> courses(@RequestHeader(IdentityHeaders.USER_ID) final UUID userId) {
        return directory.courses(userId);
    }

    private static UUID course(final String scope, final UUID courseId) {
        return switch (scope.trim().toLowerCase(Locale.ROOT)) {
            case "all" -> null;
            case "course" -> {
                if (courseId == null) {
                    throw InvalidChatRequestException.required("course_id");
                }
                yield courseId;
            }
            default -> throw new InvalidChatRequestException("scope", NotificationsErrorCode.VALIDATION_INVALID_VALUE,
                    Map.of("allowed", List.of("all", "course")), "Field 'scope' must be 'all' or 'course'.");
        };
    }

    private static String term(final String q) {
        if (q != null && q.length() > MAX_TERM_LENGTH) {
            throw new InvalidChatRequestException("q", NotificationsErrorCode.VALIDATION_TOO_LONG,
                    Map.of("max", MAX_TERM_LENGTH), "Field 'q' is too long.");
        }
        return q;
    }
}
