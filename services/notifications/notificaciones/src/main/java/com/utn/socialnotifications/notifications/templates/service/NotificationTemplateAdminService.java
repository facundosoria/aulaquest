package com.utn.socialnotifications.notifications.templates.service;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.templates.dto.NotificationTemplateCreateRequest;
import com.utn.socialnotifications.notifications.templates.dto.NotificationTemplateDetailResponse;
import com.utn.socialnotifications.notifications.templates.dto.NotificationTemplateResponse;
import com.utn.socialnotifications.notifications.templates.dto.NotificationTemplateUpdateRequest;
import com.utn.socialnotifications.notifications.templates.cache.ApprovedTemplateCacheService;
import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import com.utn.socialnotifications.notifications.templates.repository.NotificationTemplateRepository;
import com.utn.socialnotifications.notifications.templates.validation.TemplateSyntaxValidator;
import com.utn.socialnotifications.notifications.templates.validation.TemplateValidationResult;
import com.utn.socialnotifications.notifications.templates.validation.TemplateValidationException;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Admin use cases for notification templates (G02-T07): create, edit, list, inspect,
 * approve and deprecate. Orchestrates the syntax validator (G02-T03), the lifecycle
 * rules of the domain (G02-T01) and the persistence port (G02-T02).
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class NotificationTemplateAdminService {

    /** Version assigned to a brand-new template. */
    private static final int INITIAL_VERSION = 1;

    /** Template persistence port. */
    private final NotificationTemplateRepository repository;

    /** Template syntax validator. */
    private final TemplateSyntaxValidator syntaxValidator;

    /** Approved-template cache, invalidated on approval or deprecation (G02-T10). */
    private final ApprovedTemplateCacheService cache;

    /**
     * Creates the service.
     *
     * @param templateRepository template persistence port.
     * @param templateSyntaxValidator template syntax validator.
     * @param approvedTemplateCache approved-template cache.
     */
    public NotificationTemplateAdminService(final NotificationTemplateRepository templateRepository,
                                            final TemplateSyntaxValidator templateSyntaxValidator,
                                            final ApprovedTemplateCacheService approvedTemplateCache) {
        this.repository = templateRepository;
        this.syntaxValidator = templateSyntaxValidator;
        this.cache = approvedTemplateCache;
    }

    /**
     * Creates a new template in draft state (G02-T07).
     *
     * @param request creation payload.
     * @param adminId identifier of the executing admin.
     * @return the persisted template.
     */
    @Transactional
    public NotificationTemplateResponse create(final NotificationTemplateCreateRequest request, final String adminId) {
        if (!repository.listVersions(request.templateId()).isEmpty()) {
            throw ApiException.templateAlreadyExists(request.templateId());
        }
        NotificationTemplate template = buildTemplate(request, adminId);
        validate(template);
        return NotificationTemplateResponse.from(repository.save(template));
    }

    /**
     * Edits the latest version of a template. Editing an approved template creates a new
     * draft version; editing a draft keeps its version (BR-06).
     *
     * @param templateId template identifier.
     * @param request edition payload.
     * @param adminId identifier of the executing admin.
     * @return the persisted resulting version.
     */
    @Transactional
    public NotificationTemplateResponse update(final String templateId, final NotificationTemplateUpdateRequest request,
                                               final String adminId) {
        NotificationTemplate latest = latestVersion(templateId);
        if (!latest.getEventType().equals(request.eventType())) {
            throw ApiException.eventTypeImmutable(templateId);
        }
        if (latest.isDeprecated()) {
            throw ApiException.templateDeprecated(templateId);
        }
        NotificationTemplate updated = createVersion(latest, request, adminId);
        validate(updated);
        return NotificationTemplateResponse.from(repository.save(updated));
    }

    /**
     * Lists one page of the latest version of every template, optionally filtered.
     *
     * @param eventType optional event type filter.
     * @param status optional status filter.
     * @param pageable requested page.
     * @return matching templates page.
     */
    public Page<NotificationTemplateResponse> list(final String eventType, final TemplateStatus status,
                                                   final Pageable pageable) {
        List<NotificationTemplateResponse> filtered = repository.findLatestVersions().stream()
                .filter(template -> matches(template, eventType, status))
                .map(NotificationTemplateResponse::from)
                .toList();
        if (pageable == null || pageable.isUnpaged()) {
            return new PageImpl<>(filtered);
        }
        int start = (int) Math.min(pageable.getOffset(), filtered.size());
        int end = Math.min(start + pageable.getPageSize(), filtered.size());
        return new PageImpl<>(filtered.subList(start, end), pageable, filtered.size());
    }

    /**
     * Returns a template with its full version history.
     *
     * @param templateId template identifier.
     * @return the template detail.
     */
    public NotificationTemplateDetailResponse get(final String templateId) {
        List<NotificationTemplate> versions = repository.listVersions(templateId);
        if (versions.isEmpty()) {
            throw ApiException.templateNotFound(templateId);
        }
        return NotificationTemplateDetailResponse.from(versions);
    }

    /**
     * Approves the latest draft version, deprecating the approved version currently in use
     * for the same event type (BR-03).
     *
     * @param templateId template identifier.
     * @param adminId identifier of the executing admin.
     * @return the approved version.
     */
    @Transactional
    public NotificationTemplateResponse approve(final String templateId, final String adminId) {
        List<NotificationTemplate> versions = repository.listVersions(templateId);
        if (versions.isEmpty()) {
            throw ApiException.templateNotFound(templateId);
        }
        NotificationTemplate draft = versions.stream()
                .filter(NotificationTemplate::isDraft)
                .max(Comparator.comparingInt(NotificationTemplate::getVersion))
                .orElseThrow(() -> ApiException.noDraftToApprove(templateId));
        Instant now = Instant.now();
        repository.findApprovedByEventType(draft.getEventType())
                .filter(current -> !sameVersion(current, draft))
                .ifPresent(current -> repository.save(current.deprecate(adminId, now)));
        NotificationTemplateResponse approved = NotificationTemplateResponse.from(repository.save(draft.approve(adminId, now)));
        evictAfterCommit(draft.getEventType());
        return approved;
    }

    /**
     * Deprecates the approved version in use of a template.
     *
     * @param templateId template identifier.
     * @param adminId identifier of the executing admin.
     * @return the deprecated version.
     */
    @Transactional
    public NotificationTemplateResponse deprecate(final String templateId, final String adminId) {
        List<NotificationTemplate> versions = repository.listVersions(templateId);
        if (versions.isEmpty()) {
            throw ApiException.templateNotFound(templateId);
        }
        NotificationTemplate approved = versions.stream()
                .filter(NotificationTemplate::isUsable)
                .findFirst()
                .orElseThrow(() -> ApiException.noApprovedToDeprecate(templateId));
        NotificationTemplateResponse deprecated =
                NotificationTemplateResponse.from(repository.save(approved.deprecate(adminId, Instant.now())));
        evictAfterCommit(approved.getEventType());
        return deprecated;
    }

    /**
     * Drops the approved template from the cache once the write is committed.
     *
     * @param eventType event type whose approved template changed.
     */
    private void evictAfterCommit(final String eventType) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            cache.evict(eventType);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                cache.evict(eventType);
            }
        });
    }

    /**
     * Builds a new draft template from a creation payload, mapping domain rule violations to HTTP 400.
     *
     * @param request creation payload.
     * @param adminId identifier of the executing admin.
     * @return the new domain template.
     */
    private NotificationTemplate buildTemplate(final NotificationTemplateCreateRequest request, final String adminId) {
        try {
            return NotificationTemplate.builder()
                    .templateId(request.templateId())
                    .eventType(request.eventType())
                    .titleTemplate(request.titleTemplate())
                    .bodyTemplate(request.bodyTemplate())
                    .requiredVariables(request.requiredVariables())
                    .fallbackValues(request.fallbackValues())
                    .variableTypes(request.variableTypes())
                    .version(INITIAL_VERSION)
                    .status(TemplateStatus.BORRADOR)
                    .updatedByAdminId(adminId)
                    .updatedAt(Instant.now())
                    .build();
        } catch (IllegalArgumentException exception) {
            throw ApiException.templateInvalid(exception.getMessage(), exception);
        }
    }

    /**
     * Produces the next version of a template, mapping domain rule violations to HTTP 400.
     *
     * @param base version being edited.
     * @param request edition payload.
     * @param adminId identifier of the executing admin.
     * @return the resulting domain template.
     */
    private NotificationTemplate createVersion(final NotificationTemplate base,
                                               final NotificationTemplateUpdateRequest request, final String adminId) {
        try {
            return base.createVersion(request.titleTemplate(), request.bodyTemplate(),
                    request.requiredVariables(), request.fallbackValues(), request.variableTypes(),
                    adminId, Instant.now());
        } catch (IllegalArgumentException exception) {
            throw ApiException.templateInvalid(exception.getMessage(), exception);
        }
    }

    /**
     * Loads the latest version of a template or fails with 404.
     *
     * @param templateId template identifier.
     * @return the latest version.
     */
    private NotificationTemplate latestVersion(final String templateId) {
        return repository.listVersions(templateId).stream()
                .max(Comparator.comparingInt(NotificationTemplate::getVersion))
                .orElseThrow(() -> ApiException.templateNotFound(templateId));
    }

    /**
     * Checks whether a template matches the optional filters.
     *
     * @param template template to test.
     * @param eventType event type filter, may be null.
     * @param status status filter, may be null.
     * @return true when the template matches both filters.
     */
    private static boolean matches(final NotificationTemplate template, final String eventType,
                                   final TemplateStatus status) {
        boolean eventMatches = eventType == null || eventType.equals(template.getEventType());
        boolean statusMatches = status == null || status == template.getStatus();
        return eventMatches && statusMatches;
    }

    /**
     * Compares two versions by identifier and number.
     *
     * @param first first template.
     * @param second second template.
     * @return true when both refer to the same version.
     */
    private static boolean sameVersion(final NotificationTemplate first, final NotificationTemplate second) {
        return first.getTemplateId().equals(second.getTemplateId())
                && first.getVersion() == second.getVersion();
    }

    /**
     * Validates a template as text, failing with the structured validation exception.
     *
     * @param template template to validate.
     */
    private void validate(final NotificationTemplate template) {
        TemplateValidationResult result = syntaxValidator.validate(template);
        if (!result.isValid()) {
            throw new TemplateValidationException(result);
        }
    }
}
