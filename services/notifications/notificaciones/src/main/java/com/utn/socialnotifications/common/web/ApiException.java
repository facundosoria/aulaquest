package com.utn.socialnotifications.common.web;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * Business error raised by the notifications side of the service and rendered by
 * {@link GlobalExceptionHandler} as problem+json.
 *
 * <p>Besides the legacy {@code type} URI and title, every exception carries a {@link NotificationsErrorCode},
 * the variable data of the message in {@code params} (camelCase keys) and, for validation, the
 * {@code errors[]} entries. Identifiers go in {@code params}, never concatenated into the detail.
 */
public class ApiException extends RuntimeException {

    /** Header the gateway sends the user id in. */
    public static final String USER_ID_HEADER = "X-User-Id";

    private final HttpStatus status;

    private final URI type;

    private final String title;

    private final NotificationsErrorCode code;

    private final Map<String, Object> params = new LinkedHashMap<>();

    private List<Map<String, Object>> errors = List.of();

    private ApiException(final HttpStatus statusValue, final URI typeValue, final String titleValue,
                         final NotificationsErrorCode codeValue, final String detail) {
        this(statusValue, typeValue, titleValue, codeValue, detail, null);
    }

    private ApiException(final HttpStatus statusValue, final URI typeValue, final String titleValue,
                         final NotificationsErrorCode codeValue, final String detail, final Throwable cause) {
        super(detail, cause);
        this.status = statusValue;
        this.type = typeValue;
        this.title = titleValue;
        this.code = codeValue;
    }

    private ApiException param(final String name, final Object value) {
        if (value != null) {
            params.put(name, value instanceof URI || value instanceof java.util.UUID ? value.toString() : value);
        }
        return this;
    }

    private ApiException fieldErrors(final List<Map<String, Object>> entries) {
        this.errors = List.copyOf(entries);
        return this;
    }

    public static ApiException mailNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorTypes.MAIL_NOT_FOUND,
                "Mail not found", NotificationsErrorCode.NOTIFICATIONS_MAIL_NOT_FOUND,
                "No delivery is recorded for that eventId.");
    }

    /**
     * Builds the generic resource-not-found response shared with organization isolation.
     *
     * @return generic 404 exception.
     */
    public static ApiException resourceNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorTypes.ROUTE_NOT_FOUND,
                "Resource not found", NotificationsErrorCode.ROUTE_NOT_FOUND,
                "The requested resource does not exist.");
    }

    public static ApiException mailNotFound(final Object eventId) {
        return mailNotFound().param("eventId", eventId);
    }

    /**
     * Builds the same generic 404 used for a missing organization-scoped resource.
     *
     * @return the exception.
     */
    public static ApiException organizationContextRequired() {
        return organizationContextRequired(null);
    }

    /**
     * The request has no organization context, keeping what revealed it as the cause.
     *
     * @param cause failure that showed the organization is missing, may be {@code null}.
     * @return the 404 refusal.
     */
    public static ApiException organizationContextRequired(final Throwable cause) {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorTypes.ORGANIZATION_CONTEXT_REQUIRED,
                "Organization context required", NotificationsErrorCode.ORGANIZATION_CONTEXT_REQUIRED,
                "The request has no organization context.", cause);
    }

    /**
     * The {@code organization_id} query names another organization than the request context. The query is
     * never a source of organization: it is only compared with it.
     *
     * @return the 403 refusal.
     */
    public static ApiException organizationMismatch() {
        return new ApiException(HttpStatus.FORBIDDEN, ErrorTypes.ORGANIZATION_MISMATCH,
                "Organization mismatch", NotificationsErrorCode.FORBIDDEN,
                "The organization_id query differs from the organization of the request.");
    }

    /**
     * A service called an organization-scoped route without {@code X-Organization-Id}.
     *
     * @return the 403 refusal.
     */
    public static ApiException organizationRequired() {
        return new ApiException(HttpStatus.FORBIDDEN, ErrorTypes.ORGANIZATION_REQUIRED,
                "Organization required", NotificationsErrorCode.FORBIDDEN,
                "A service call to an organization-scoped route must carry the organization header.");
    }

    /**
     * The {@code organization_id} query is not a UUID.
     *
     * @return the 400 refusal.
     */
    public static ApiException organizationQueryMalformed() {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorTypes.VALIDATION,
                "Invalid organization_id", NotificationsErrorCode.VALIDATION_ERROR,
                "The organization_id query must be a UUID.");
    }

    public static ApiException userNotificationNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorTypes.USER_NOTIFICATION_NOT_FOUND,
                "Notification not found", NotificationsErrorCode.NOTIFICATIONS_USER_NOTIFICATION_NOT_FOUND,
                "No notification is recorded for that id and user.");
    }

    /**
     * The course group has no invite to accept or decline: it was paused, emptied or deleted.
     *
     * @return 404 NOTIFICATIONS_EXTERNAL_INVITATION_NOT_FOUND.
     */
    public static ApiException externalInvitationNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorTypes.EXTERNAL_INVITATION_NOT_FOUND,
                "Invitation not found", NotificationsErrorCode.NOTIFICATIONS_EXTERNAL_INVITATION_NOT_FOUND,
                "That course group has no invite to answer.");
    }

    /**
     * Builds the 400 sent when the gateway did not forward an X-User-Id header.
     *
     * @return the exception.
     */
    public static ApiException invalidBounceReport() {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorTypes.VALIDATION,
                "Invalid request", NotificationsErrorCode.VALIDATION_ERROR, "The bounce report has no kind.")
                .fieldErrors(List.of(FieldErrors.entry("kind", NotificationsErrorCode.VALIDATION_REQUIRED)));
    }

    public static ApiException missingUserIdentity() {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorTypes.VALIDATION,
                "Invalid request", NotificationsErrorCode.VALIDATION_ERROR, "Missing or invalid X-User-Id identity.")
                .fieldErrors(List.of(FieldErrors.entry(USER_ID_HEADER, NotificationsErrorCode.VALIDATION_REQUIRED)));
    }

    /**
     * Builds the 400 sent when the X-User-Id header is not a UUID. The header value is not echoed back.
     *
     * @param cause parse failure.
     * @return the exception.
     */
    public static ApiException missingUserIdentity(final Throwable cause) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorTypes.VALIDATION,
                "Invalid request", NotificationsErrorCode.VALIDATION_ERROR, "Missing or invalid X-User-Id identity.",
                cause)
                .fieldErrors(List.of(FieldErrors.entry(USER_ID_HEADER,
                        NotificationsErrorCode.VALIDATION_INVALID_FORMAT)));
    }

    public static ApiException notAuthenticated() {
        return new ApiException(HttpStatus.UNAUTHORIZED, ErrorTypes.NOT_AUTHENTICATED,
                "Not authenticated", NotificationsErrorCode.UNAUTHENTICATED,
                "The request carries no valid user identity.");
    }

    /**
     * The identity is present but unusable (a subject that is not a UUID).
     *
     * @param cause parsing failure, kept for the log.
     * @return 401 UNAUTHENTICATED.
     */
    public static ApiException notAuthenticated(final Throwable cause) {
        return new ApiException(HttpStatus.UNAUTHORIZED, ErrorTypes.NOT_AUTHENTICATED,
                "Not authenticated", NotificationsErrorCode.UNAUTHENTICATED,
                "The request carries no valid user identity.", cause);
    }

    public static ApiException notTheDocente() {
        return new ApiException(HttpStatus.FORBIDDEN, ErrorTypes.ACCESS_DENIED,
                "Access denied", NotificationsErrorCode.FORBIDDEN,
                "Only the docente in the request may publish this desafío.");
    }

    public static ApiException commissionNotProjected() {
        return new ApiException(HttpStatus.FORBIDDEN, ErrorTypes.ACCESS_DENIED,
                "Access denied", NotificationsErrorCode.FORBIDDEN,
                "This comisión is not in the course projection, so its titular docente cannot be verified.");
    }

    public static ApiException notTheCourseTitular() {
        return new ApiException(HttpStatus.FORBIDDEN, ErrorTypes.ACCESS_DENIED,
                "Access denied", NotificationsErrorCode.FORBIDDEN,
                "Only the docente titular of the course or an administrator may read its calibration state.");
    }

    /**
     * The caller is not enrolled in the course whose groups were asked for.
     *
     * @return 403 ACCESS_DENIED.
     */
    public static ApiException notACourseMember() {
        return new ApiException(HttpStatus.FORBIDDEN, ErrorTypes.ACCESS_DENIED,
                "Access denied", NotificationsErrorCode.FORBIDDEN,
                "Only members of the course may see its external groups.");
    }

    /**
     * The caller is not a professor of the course whose groups were asked to change.
     *
     * @return 403 ACCESS_DENIED.
     */
    public static ApiException notTheCourseProfessor() {
        return new ApiException(HttpStatus.FORBIDDEN, ErrorTypes.ACCESS_DENIED,
                "Access denied", NotificationsErrorCode.FORBIDDEN,
                "Only a professor of the course or an administrator may configure its external groups.");
    }

    public static ApiException courseCalibrationNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorTypes.COURSE_CALIBRATION_NOT_FOUND,
                "Calibration not found", NotificationsErrorCode.NOTIFICATIONS_COURSE_CALIBRATION_NOT_FOUND,
                "No calibration state is projected for that course.");
    }

    public static ApiException courseCalibrationNotFound(final Object courseId) {
        return courseCalibrationNotFound().param("courseId", courseId);
    }

    public static ApiException governanceAlertNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorTypes.GOVERNANCE_ALERT_NOT_FOUND,
                "Alert not found", NotificationsErrorCode.NOTIFICATIONS_GOVERNANCE_ALERT_NOT_FOUND,
                "No governance alert is recorded with that id for this caller.");
    }

    public static ApiException triggerNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorTypes.TRIGGER_NOT_FOUND,
                "Trigger not found", NotificationsErrorCode.NOTIFICATIONS_TRIGGER_NOT_FOUND,
                "No trigger is registered with that trigger id.");
    }

    public static ApiException triggerNotFound(final String triggerId) {
        return triggerNotFound().param("triggerId", triggerId);
    }

    public static ApiException triggerAlreadyExists() {
        return new ApiException(HttpStatus.CONFLICT, ErrorTypes.TRIGGER_ALREADY_EXISTS,
                "Trigger already exists", NotificationsErrorCode.NOTIFICATIONS_TRIGGER_ALREADY_EXISTS,
                "A trigger with that trigger id is already registered.");
    }

    public static ApiException triggerAlreadyExists(final Throwable cause) {
        return new ApiException(HttpStatus.CONFLICT, ErrorTypes.TRIGGER_ALREADY_EXISTS,
                "Trigger already exists", NotificationsErrorCode.NOTIFICATIONS_TRIGGER_ALREADY_EXISTS,
                "A trigger with that trigger id is already registered.", cause);
    }

    public static ApiException triggerAlreadyExists(final String triggerId) {
        return triggerAlreadyExists().param("triggerId", triggerId);
    }

    public static ApiException triggerAlreadyExists(final String triggerId, final Throwable cause) {
        return triggerAlreadyExists(cause).param("triggerId", triggerId);
    }

    public static ApiException invalidTemplateReference() {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorTypes.INVALID_TEMPLATE_REFERENCE,
                "Invalid template reference", NotificationsErrorCode.NOTIFICATIONS_INVALID_TEMPLATE_REFERENCE,
                "The referenced notification template is not available.");
    }

    public static ApiException invalidTemplateReference(final String templateId) {
        return invalidTemplateReference().param("templateId", templateId);
    }

    /**
     * Builds the 422 for a trigger pointing at a template it cannot use.
     *
     * @param templateId referenced template.
     * @param reason {@code NOT_FOUND}, {@code NOT_APPROVED} or {@code NOT_ACTIVE}.
     * @return the exception, with {@code templateId} and {@code reason} in params.
     */
    public static ApiException invalidTemplateReference(final String templateId, final String reason) {
        String detail = switch (reason) {
            case "NOT_FOUND" -> "No notification template with that id exists.";
            case "NOT_APPROVED" -> "The notification template has no approved version yet.";
            case "NOT_ACTIVE" -> "The notification template is deprecated.";
            default -> "The referenced notification template is not available.";
        };
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorTypes.INVALID_TEMPLATE_REFERENCE,
                "Invalid template reference", NotificationsErrorCode.NOTIFICATIONS_INVALID_TEMPLATE_REFERENCE, detail)
                .param("templateId", templateId)
                .param("reason", reason);
    }

    public static ApiException triggerUpdateWithoutChange() {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorTypes.VALIDATION,
                "Invalid request", NotificationsErrorCode.NOTIFICATIONS_TRIGGER_UPDATE_WITHOUT_CHANGE,
                "The update must change at least one field.");
    }

    public static ApiException triggerConcurrentlyModified() {
        return new ApiException(HttpStatus.CONFLICT, ErrorTypes.TRIGGER_CONCURRENTLY_MODIFIED,
                "Trigger concurrently modified", NotificationsErrorCode.NOTIFICATIONS_TRIGGER_CONCURRENTLY_MODIFIED,
                "The trigger was modified by another request; reload and retry.");
    }

    public static ApiException triggerConcurrentlyModified(final Throwable cause) {
        return new ApiException(HttpStatus.CONFLICT, ErrorTypes.TRIGGER_CONCURRENTLY_MODIFIED,
                "Trigger concurrently modified", NotificationsErrorCode.NOTIFICATIONS_TRIGGER_CONCURRENTLY_MODIFIED,
                "The trigger was modified by another request; reload and retry.", cause);
    }

    public static ApiException systemTriggerCannotBeDisabled() {
        return new ApiException(HttpStatus.CONFLICT, ErrorTypes.SYSTEM_TRIGGER_CANNOT_BE_DISABLED,
                "System trigger cannot be disabled",
                NotificationsErrorCode.NOTIFICATIONS_SYSTEM_TRIGGER_CANNOT_BE_DISABLED,
                "The trigger is mandatory and cannot be disabled.");
    }

    /**
     * Builds a 404 for an unknown notification template.
     *
     * @param templateId identifier that was not found.
     * @return the exception.
     */
    public static ApiException templateNotFound(final String templateId) {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorTypes.TEMPLATE_NOT_FOUND, "Template not found",
                NotificationsErrorCode.NOTIFICATIONS_TEMPLATE_NOT_FOUND,
                "No notification template with that id exists.").param("templateId", templateId);
    }

    /**
     * Builds a 409 for an already existing template identifier.
     *
     * @param templateId duplicated identifier.
     * @return the exception.
     */
    public static ApiException templateAlreadyExists(final String templateId) {
        return new ApiException(HttpStatus.CONFLICT, ErrorTypes.TEMPLATE_CONFLICT, "Template already exists",
                NotificationsErrorCode.NOTIFICATIONS_TEMPLATE_ALREADY_EXISTS,
                "A notification template with that id already exists.").param("templateId", templateId);
    }

    /**
     * Builds a 409 when a deprecated template is edited.
     *
     * @param templateId template identifier.
     * @return the exception.
     */
    public static ApiException templateDeprecated(final String templateId) {
        return new ApiException(HttpStatus.CONFLICT, ErrorTypes.TEMPLATE_CONFLICT, "Template conflict",
                NotificationsErrorCode.NOTIFICATIONS_TEMPLATE_DEPRECATED,
                "Deprecated templates cannot be edited.").param("templateId", templateId);
    }

    /**
     * Builds a 400 for a template that violates a domain rule.
     *
     * @param detail explanation of the violation.
     * @return the exception.
     */
    public static ApiException templateInvalid(final String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorTypes.TEMPLATE_VALIDATION, "Invalid template",
                NotificationsErrorCode.NOTIFICATIONS_TEMPLATE_INVALID, detail);
    }

    /**
     * Builds a 400 for a template that violates a domain rule, preserving the cause.
     *
     * @param detail explanation of the violation.
     * @param cause root cause of the violation.
     * @return the exception.
     */
    public static ApiException templateInvalid(final String detail, final Throwable cause) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorTypes.TEMPLATE_VALIDATION, "Invalid template",
                NotificationsErrorCode.NOTIFICATIONS_TEMPLATE_INVALID, detail, cause);
    }

    /**
     * Builds a 409 when a template has no draft version to approve.
     *
     * @param templateId template identifier.
     * @return the exception.
     */
    public static ApiException noDraftToApprove(final String templateId) {
        return new ApiException(HttpStatus.CONFLICT, ErrorTypes.TEMPLATE_CONFLICT, "Template conflict",
                NotificationsErrorCode.NOTIFICATIONS_TEMPLATE_NO_DRAFT,
                "The template has no draft version to approve.").param("templateId", templateId);
    }

    /**
     * Builds a 409 when a template has no approved version to deprecate.
     *
     * @param templateId template identifier.
     * @return the exception.
     */
    public static ApiException noApprovedToDeprecate(final String templateId) {
        return new ApiException(HttpStatus.CONFLICT, ErrorTypes.TEMPLATE_CONFLICT, "Template conflict",
                NotificationsErrorCode.NOTIFICATIONS_TEMPLATE_NO_APPROVED_VERSION,
                "The template has no approved version to deprecate.").param("templateId", templateId);
    }

    /**
     * Builds a 409 when an edit tries to change the event type of a template.
     *
     * @param templateId template identifier.
     * @return the exception.
     */
    public static ApiException eventTypeImmutable(final String templateId) {
        return new ApiException(HttpStatus.CONFLICT, ErrorTypes.TEMPLATE_CONFLICT, "Template conflict",
                NotificationsErrorCode.NOTIFICATIONS_TEMPLATE_EVENT_TYPE_IMMUTABLE,
                "The event type of a template cannot be changed.").param("templateId", templateId);
    }

    /**
     * Builds a 400 when a professor submits a link this service must not call.
     *
     * @param field JSON field that carried the link.
     * @param fieldCode {@code VALIDATION_INVALID_VALUE} or {@code VALIDATION_TOO_LONG}.
     * @param fieldParams {@code max} for a link that is too long, otherwise empty.
     * @param detail what was rejected.
     * @return the exception.
     */
    public static ApiException invalidExternalUrl(final String field, final NotificationsErrorCode fieldCode,
                                                  final Map<String, Object> fieldParams, final String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorTypes.VALIDATION, "Invalid request",
                NotificationsErrorCode.VALIDATION_ERROR, detail)
                .fieldErrors(List.of(FieldErrors.entry(field, fieldCode, fieldParams)));
    }

    /**
     * Builds a 404 for an unknown notification category.
     *
     * @return the exception.
     */
    public static ApiException categoryNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorTypes.CATEGORY_NOT_FOUND,
                "Category not found", NotificationsErrorCode.NOTIFICATIONS_CATEGORY_NOT_FOUND,
                "No notification category is registered with that code.");
    }

    /**
     * Builds a 409 for a duplicated category code.
     *
     * @param cause optional underlying failure.
     * @return the exception.
     */
    public static ApiException categoryAlreadyExists(final Throwable cause) {
        return new ApiException(HttpStatus.CONFLICT, ErrorTypes.CATEGORY_ALREADY_EXISTS,
                "Category already exists", NotificationsErrorCode.NOTIFICATIONS_CATEGORY_ALREADY_EXISTS,
                "A notification category with that code is already registered.", cause);
    }

    /**
     * Builds a 400 for a category update that changes nothing.
     *
     * @return the exception.
     */
    public static ApiException categoryUpdateWithoutChange() {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorTypes.VALIDATION,
                "Invalid request", NotificationsErrorCode.NOTIFICATIONS_CATEGORY_UPDATE_WITHOUT_CHANGE,
                "The update must change at least one field.");
    }

    /**
     * Builds a 409 for an attempt to disable or delete a system category.
     *
     * @return the exception.
     */
    public static ApiException systemCategoryProtected() {
        return new ApiException(HttpStatus.CONFLICT, ErrorTypes.SYSTEM_CATEGORY_PROTECTED,
                "System category is protected", NotificationsErrorCode.NOTIFICATIONS_SYSTEM_CATEGORY_PROTECTED,
                "The category is system-defined and cannot be disabled or deleted.");
    }

    /**
     * Builds a 409 for an optimistic-locking conflict on the category catalog.
     *
     * @param cause underlying failure.
     * @return the exception.
     */
    public static ApiException categoryConcurrentlyModified(final Throwable cause) {
        return new ApiException(HttpStatus.CONFLICT, ErrorTypes.CATEGORY_CONCURRENTLY_MODIFIED,
                "Category concurrently modified", NotificationsErrorCode.NOTIFICATIONS_CATEGORY_CONCURRENTLY_MODIFIED,
                "The category catalog was modified by another request; reload and retry.", cause);
    }

    /**
     * Builds a 400 for a malformed category code or notification type.
     *
     * @param field name of the offending field.
     * @return the exception.
     */
    public static ApiException invalidCategoryCode(final String field) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorTypes.VALIDATION, "Invalid request",
                NotificationsErrorCode.VALIDATION_ERROR,
                field + " must be SCREAMING_SNAKE_CASE and at most 50 characters.")
                .fieldErrors(List.of(FieldErrors.entry(field, NotificationsErrorCode.VALIDATION_INVALID_FORMAT)));
    }

    /**
     * Builds a 400 for a catalog change sent without a reason.
     *
     * @return the exception.
     */
    public static ApiException categoryReasonRequired() {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorTypes.VALIDATION, "Invalid request",
                NotificationsErrorCode.VALIDATION_ERROR, "A reason is required for every category catalog change.")
                .fieldErrors(List.of(FieldErrors.entry("reason", NotificationsErrorCode.VALIDATION_REQUIRED)));
    }

    /**
     * Builds a 400 for a malformed bell filter parameter.
     *
     * @param detail which parameter was rejected and why.
     * @return the exception.
     */
    public static ApiException invalidNotificationFilter(final String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorTypes.VALIDATION, "Invalid request",
                NotificationsErrorCode.VALIDATION_ERROR, detail);
    }

    /**
     * Builds a 400 for a malformed bell filter parameter, keeping the parse failure.
     *
     * @param detail which parameter was rejected and why.
     * @param cause underlying parse failure.
     * @return the exception.
     */
    public static ApiException invalidNotificationFilter(final String detail, final Throwable cause) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorTypes.VALIDATION, "Invalid request",
                NotificationsErrorCode.VALIDATION_ERROR, detail, cause);
    }

    /**
     * Builds a 404 for a notification type without a category mapping.
     *
     * @return the exception.
     */
    public static ApiException typeMappingNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorTypes.TYPE_MAPPING_NOT_FOUND,
                "Type mapping not found", NotificationsErrorCode.NOTIFICATIONS_TYPE_MAPPING_NOT_FOUND,
                "The notification type has no category mapping.");
    }

    /**
     * Backward-compatible helper for invalid external URLs or parameters.
     *
     * @param detail explanation of what is invalid.
     * @return the exception.
     */
    public static ApiException invalidExternalUrl(final String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorTypes.VALIDATION, "Invalid request",
                NotificationsErrorCode.VALIDATION_ERROR, detail);
    }

    /**
     * Builds a 400 Bad Request error with validation type.
     *
     * @param detail explanation of what is invalid.
     * @return the exception.
     */
    public static ApiException badRequest(final String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorTypes.VALIDATION, "Invalid request",
                NotificationsErrorCode.VALIDATION_ERROR, detail);
    }

    public HttpStatus getStatus() {
        return status;
    }

    public URI getType() {
        return type;
    }

    public String getTitle() {
        return title;
    }

    /**
     * Gets the contract code.
     *
     * @return error code.
     */
    public NotificationsErrorCode getCode() {
        return code;
    }

    /**
     * Gets the variable data of the message.
     *
     * @return params with camelCase keys; empty when there are none.
     */
    public Map<String, Object> getParams() {
        return Map.copyOf(params);
    }

    /**
     * Gets the validation entries.
     *
     * @return errors[] entries; empty when the error is not a validation error.
     */
    public List<Map<String, Object>> getErrors() {
        return errors;
    }
}
