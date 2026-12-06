package com.utn.socialnotifications.chat.directory;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.common.web.ApiException;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Global user search for the ADMIN support console (HU3/5, T04).
 *
 * <p>It is the only admin surface of the chat module. The caller is the gateway identity, and the
 * {@code ADMIN} role is enforced by method security; a non-admin authenticated caller gets 403 and an
 * anonymous one 401, both as {@code application/problem+json}. The search itself is served by the
 * Users service; this endpoint wraps it and caps the page size.</p>
 */
@RestController
@RequestMapping("/api/chat/admin")
@RequirePermission(value = "notifications.directory.read", legacyRoles = {"ADMIN"})
@SuppressWarnings("PMD.CommentSize")
public class AdminUserDirectoryController {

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
    public AdminUserDirectoryController(final UserDirectoryService service) {
        this.directory = service;
    }

    /**
     * Searches the active accounts of the caller's organization.
     *
     * @param q search term, 2 to 100 characters.
     * @param page zero-based page index.
     * @param size page size, capped at the story's limit.
     * @param principalType gateway principal type.
     * @param organizationId organization context injected by the gateway; absent answers 404.
     * @return one page of matching accounts.
     */
    @GetMapping("/users")
    public DirectorySearchPage users(
            @RequestParam("q") final String q,
            @RequestParam(name = "page", defaultValue = "0") final int page,
            @RequestParam(name = "size", defaultValue = "" + DEFAULT_PAGE_SIZE) final int size,
            @RequestHeader(value = IdentityHeaders.PRINCIPAL_TYPE, required = false) final String principalType,
            @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID, required = false) final UUID organizationId) {
        if (!"user".equals(principalType)) {
            throw new AccessDeniedException("Only end users may search the user directory.");
        }
        if (organizationId == null) {
            throw ApiException.organizationContextRequired();
        }
        final int pageSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        return directory.search(q, Math.max(0, page), pageSize, organizationId);
    }
}
