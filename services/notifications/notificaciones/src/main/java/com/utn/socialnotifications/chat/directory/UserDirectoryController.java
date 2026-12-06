package com.utn.socialnotifications.chat.directory;

import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.common.web.ApiException;
import java.util.UUID;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Global user search and lookup endpoint for authorized roles (TEACHER, ADMIN, STUDENT) (L4; Joaco global directory).
 *
 * <p>Exposes directory search for teachers (Santoro panel, L4) and students (global directory),
 * backing on the cached {@link UserDirectoryService}.</p>
 */
@RestController
@RequestMapping({ "${app.chat.api-path:/api/notifications/chat}/directory", "/api/chat/directory" })
@SuppressWarnings("PMD.CommentSize")
public class UserDirectoryController {

    /** Page size the story fixes. */
    private static final int DEFAULT_PAGE_SIZE = 20;

    /** Largest page a caller may ask for. */
    private static final int MAX_PAGE_SIZE = 50;

    /** Cached directory access. */
    private final UserDirectoryService directory;

    /**
     * Creates the controller.
     *
     * @param service cached directory access.
     */
    public UserDirectoryController(final UserDirectoryService service) {
        this.directory = service;
    }

    /**
     * Searches active accounts by a free-text term.
     *
     * @param q search term, 2 to 100 characters.
     * @param page zero-based page index.
     * @param size page size, capped at the story's limit.
     * @param organizationId organization context injected by the gateway; absent answers 404.
     * @return one page of matching accounts.
     */
    @GetMapping("/users")
    @RequirePermission(value = "notifications.chat-directory.read",
            legacyRoles = {"PROFESSOR", "STUDENT", "TEACHER"})
    public DirectorySearchPage search(
            @RequestParam("q") final String q,
            @RequestParam(name = "page", defaultValue = "0") final int page,
            @RequestParam(name = "size", defaultValue = "" + DEFAULT_PAGE_SIZE) final int size,
            @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID, required = false) final UUID organizationId) {
        if (organizationId == null) {
            throw ApiException.organizationContextRequired();
        }
        final int pageSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        return directory.search(q, Math.max(0, page), pageSize, organizationId);
    }

    /**
     * Looks up one account by identifier.
     *
     * @param userId user identifier.
     * @param organizationId organization context injected by the gateway; absent answers 404.
     * @return the account details.
     */
    @GetMapping("/users/{userId}")
    @RequirePermission(value = "notifications.chat-directory.read",
            legacyRoles = {"PROFESSOR", "STUDENT", "TEACHER"})
    public DirectoryLookup lookup(
            @PathVariable("userId") final UUID userId,
            @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID, required = false) final UUID organizationId) {
        if (organizationId == null) {
            throw ApiException.organizationContextRequired();
        }
        return directory.lookup(userId, organizationId);
    }
}
