package com.utn.socialnotifications.notifications.terms;

import java.util.UUID;

/**
 * Placeholder wired when {@code app.notifications.terms.active-users.enabled} is false. It reports itself
 * as not configured, so terms notices are logged and skipped instead of being sent to nobody.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class UnconfiguredActiveUserDirectory implements ActiveUserDirectory {

    @Override
    public boolean isConfigured() {
        return false;
    }

    @Override
    public ActiveUserPage fetch(final int page, final int size, final UUID organizationId) {
        throw new IllegalStateException("The tpi-users active user ids adapter is disabled");
    }
}
