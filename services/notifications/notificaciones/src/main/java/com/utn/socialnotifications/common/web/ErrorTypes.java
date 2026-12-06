package com.utn.socialnotifications.common.web;

import java.net.URI;

public final class ErrorTypes {

    private static final String BASE = "https://tpi.utn.frc/errors/";

    public static final URI VALIDATION = URI.create(BASE + "validation");

    public static final URI NOT_AUTHENTICATED = URI.create(BASE + "not-authenticated");

    public static final URI ACCESS_DENIED = URI.create(BASE + "access-denied");

    /** Problem type of a request that carries no organization context where one is required. */
    public static final URI ORGANIZATION_CONTEXT_REQUIRED = URI.create(BASE + "organization-context-required");

    /** The {@code organization_id} query of a request differs from the organization of the request context. */
    public static final URI ORGANIZATION_MISMATCH = URI.create(BASE + "organization-mismatch");

    /** A service called an organization-scoped route without the organization header. */
    public static final URI ORGANIZATION_REQUIRED = URI.create(BASE + "organization-required");

    public static final URI ROUTE_NOT_FOUND = URI.create(BASE + "route-not-found");

    public static final URI MAIL_NOT_FOUND = URI.create(BASE + "mail-not-found");

    public static final URI USER_NOTIFICATION_NOT_FOUND = URI.create(BASE + "user-notification-not-found");

    /** No invite to offer for that course group. */
    public static final URI EXTERNAL_INVITATION_NOT_FOUND = URI.create(BASE + "external-invitation-not-found");

    public static final URI TRIGGER_NOT_FOUND = URI.create(BASE + "trigger-not-found");

    public static final URI TRIGGER_ALREADY_EXISTS = URI.create(BASE + "trigger-already-exists");

    public static final URI INVALID_TEMPLATE_REFERENCE = URI.create(BASE + "invalid-template-reference");

    public static final URI TRIGGER_CONCURRENTLY_MODIFIED = URI.create(BASE + "trigger-concurrently-modified");

    public static final URI SYSTEM_TRIGGER_CANNOT_BE_DISABLED = URI.create(BASE + "system-trigger-cannot-be-disabled");

    public static final URI TEMPLATE_NOT_FOUND = URI.create(BASE + "template-not-found");

    public static final URI TEMPLATE_CONFLICT = URI.create(BASE + "template-conflict");

    public static final URI TEMPLATE_VALIDATION = URI.create(BASE + "template-validation");

    /** Requested AI-governance alert does not exist, or does not belong to the caller. */
    public static final URI GOVERNANCE_ALERT_NOT_FOUND = URI.create(BASE + "governance-alert-not-found");

    /** No calibration state has been projected for the requested course yet. */
    public static final URI COURSE_CALIBRATION_NOT_FOUND = URI.create(BASE + "course-calibration-not-found");

    /** Requested notification category does not exist. */
    public static final URI CATEGORY_NOT_FOUND = URI.create(BASE + "category-not-found");

    /** A notification category with that code already exists. */
    public static final URI CATEGORY_ALREADY_EXISTS = URI.create(BASE + "category-already-exists");

    /** The category is system-defined and cannot be disabled or deleted. */
    public static final URI SYSTEM_CATEGORY_PROTECTED = URI.create(BASE + "system-category-protected");

    /** The category catalog changed under a concurrent request. */
    public static final URI CATEGORY_CONCURRENTLY_MODIFIED = URI.create(BASE + "category-concurrently-modified");

    /** The notification type has no category mapping. */
    public static final URI TYPE_MAPPING_NOT_FOUND = URI.create(BASE + "type-mapping-not-found");

    private ErrorTypes() {
    }
}
