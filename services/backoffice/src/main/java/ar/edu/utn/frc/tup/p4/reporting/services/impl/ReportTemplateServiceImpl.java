package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportTemplateDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ReportTemplate;
import ar.edu.utn.frc.tup.p4.reporting.mappers.ReportTemplateMapper;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ReportTemplateRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.ReportTemplateService;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportPeriodResolver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Implementation of {@link ReportTemplateService}: private templates, bound
 * to their owner, with the course authorized before it is stored.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ReportTemplateServiceImpl implements ReportTemplateService {

    /** Saved templates. */
    private final ReportTemplateRepository reportTemplateRepository;

    /** Checks that the caller may use the course of a template. */
    private final ReportTemplateCourseGuard courseGuard;

    /** Maps the entity to its DTO and back. */
    private final ReportTemplateMapper reportTemplateMapper;

    /** Resolves and validates explicit template periods against SYS-05 limits. */
    private final ObjectProvider<ReportPeriodResolver> periodResolverProvider;

    /** Opens short read-only transactions without holding a connection. */
    private final PlatformTransactionManager transactionManager;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<ReportTemplateDto> list(String ownerId) {
        requireOwner(ownerId);
        UUID organizationId = OrganizationContext.requireOrganizationId();
        List<ReportTemplate> candidates = readOnly(() -> findTemplates(organizationId, ownerId));
        Map<String, Boolean> authorizedCourses = new HashMap<>();
        Map<Long, Boolean> authorizedPlatformTemplates = new HashMap<>();
        for (ReportTemplate template : candidates) {
            String courseId = template.getCourseId();
            if (courseId == null) {
                authorizedPlatformTemplates.put(template.getId(), canReadCourse(null, template.getId()));
            } else {
                authorizedCourses.computeIfAbsent(courseId, key -> canReadCourse(key, template.getId()));
            }
        }
        return readOnly(() -> findTemplates(organizationId, ownerId).stream()
                .filter(template -> Boolean.TRUE.equals(template.getCourseId() == null
                        ? authorizedPlatformTemplates.get(template.getId())
                        : authorizedCourses.get(template.getCourseId())))
                .map(this::readableForCaller)
                .flatMap(Optional::stream)
                .toList());
    }

    /**
     * Reads private templates with transaction-local organization scope applied.
     *
     * @param organizationId organization identifier
     * @param ownerId caller identifier
     * @return templates in their stable display order
     */
    private List<ReportTemplate> findTemplates(UUID organizationId, String ownerId) {
        courseGuard.applyOrganizationScope();
        return reportTemplateRepository.findByOrganizationIdAndOwnerIdOrderByFavoriteDescNameAscIdAsc(
                organizationId, ownerId);
    }

    /**
     * Runs a database-only read in its own short transaction.
     *
     * @param read database work, without remote authorization calls
     * @param <T> result type
     * @return non-null read result
     */
    private <T> T readOnly(Supplier<T> read) {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setReadOnly(true);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return Objects.requireNonNull(transaction.execute(status -> read.get()));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public ReportTemplateDto create(String ownerId, ReportTemplateDto request) {
        requireOwner(ownerId);
        ReportTemplateDto template = normalize(request);
        validatePeriod(template.getConfig());
        courseGuard.authorize(template.getCourseId());
        ReportTemplate entity = reportTemplateMapper.toEntity(ownerId, template);
        entity.setOrganizationId(OrganizationContext.requireOrganizationId());
        ReportTemplate saved = reportTemplateRepository.save(entity);
        return reportTemplateMapper.toDto(saved);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public ReportTemplateDto update(String ownerId, Long id, ReportTemplateDto request) {
        requireOwner(ownerId);
        UUID organizationId = OrganizationContext.requireOrganizationId();
        courseGuard.applyOrganizationScope();
        ReportTemplate existing = findOwned(ownerId, id, organizationId);
        ReportTemplateDto template = normalize(request);
        validatePeriod(template.getConfig());
        courseGuard.authorize(template.getCourseId());
        reportTemplateMapper.apply(existing, template);
        return reportTemplateMapper.toDto(reportTemplateRepository.save(existing));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public void delete(String ownerId, Long id) {
        requireOwner(ownerId);
        UUID organizationId = OrganizationContext.requireOrganizationId();
        courseGuard.applyOrganizationScope();
        reportTemplateRepository.delete(findOwned(ownerId, id, organizationId));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public ReportTemplateDto updateFavorite(String ownerId, Long id, boolean favorite) {
        requireOwner(ownerId);
        UUID organizationId = OrganizationContext.requireOrganizationId();
        courseGuard.applyOrganizationScope();
        ReportTemplate existing = findOwned(ownerId, id, organizationId);
        existing.setFavorite(favorite);
        return reportTemplateMapper.toDto(reportTemplateRepository.save(existing));
    }

    // A template that cannot be read, e.g. it names a metric that left the
    // allow-list, must not fail the whole list: it is left out and logged.
    // The mapper stays strict, so nothing ever runs a stale definition.
    /**
     * Maps a template for the list.
     *
     * @param template the saved template
     * @return its DTO, or nothing when its stored definition cannot be read
     */
    private Optional<ReportTemplateDto> readableForCaller(ReportTemplate template) {
        try {
            return Optional.of(reportTemplateMapper.toDto(template));
        } catch (IllegalStateException e) {
            log.warn("Template {} is left out of the list: {}", template.getId(), e.getMessage());
            return Optional.empty();
        } catch (AccessDeniedException | ResponseStatusException e) {
            return Optional.empty();
        }
    }

    /**
     * Authorizes a distinct course without caching template-mapping failures.
     *
     * @param courseId stored course identifier, or null for the organization
     * @param templateId template identifier for failure diagnostics
     * @return whether the course is readable
     */
    private boolean canReadCourse(String courseId, Long templateId) {
        try {
            courseGuard.authorizeUnapplied(courseId);
            return true;
        } catch (IllegalStateException failure) {
            log.warn("Template {} for course {} is left out of the list: {}",
                    templateId, courseId, failure.getMessage());
            return false;
        } catch (AccessDeniedException | ResponseStatusException denied) {
            return false;
        }
    }

    /**
     * Validates an explicit template period against SYS-05 limits when present.
     *
     * @param config normalized template configuration
     */
    private void validatePeriod(ReportConfigDto config) {
        if (config.getFrom() == null && config.getTo() == null) {
            return;
        }
        ReportPeriodResolver resolver = periodResolverProvider != null
                ? periodResolverProvider.getIfAvailable()
                : null;
        if (resolver != null) {
            resolver.resolve(config.getFrom(), config.getTo());
        }
    }

    /**
     * Requires an owner: a template is always someone's.
     *
     * @param ownerId the caller
     */
    private static void requireOwner(String ownerId) {
        if (ownerId == null || ownerId.isBlank()) {
            throw new IllegalArgumentException("The owner of the template must not be blank");
        }
    }

    /**
     * Finds a template owned by the caller in the current organization.
     *
     * @param ownerId the caller
     * @param id template identifier
     * @param organizationId organization identifier
     * @return the template
     */
    private ReportTemplate findOwned(String ownerId, Long id, UUID organizationId) {
        return reportTemplateRepository.findByIdAndOrganizationIdAndOwnerId(id, organizationId, ownerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Template not found"));
    }

    // The template and configuration must name the same course.
    /**
     * Cleans the request: trims the name and reconciles the course.
     *
     * @param request the template as received
     * @return the template ready to authorize and store
     */
    private static ReportTemplateDto normalize(ReportTemplateDto request) {
        if (request == null) {
            throw new IllegalArgumentException("The template is required");
        }
        if (request.getName() == null || request.getName().isBlank()) {
            throw new IllegalArgumentException("The template name must not be blank");
        }
        ReportConfigDto config = request.getConfig();
        if (config == null) {
            throw new IllegalArgumentException("The template configuration is required");
        }
        String templateCourse = cleanCourse(request.getCourseId());
        String configCourse = cleanCourse(config.getCourseId());
        if (templateCourse != null && configCourse != null && !templateCourse.equals(configCourse)) {
            throw new IllegalArgumentException("The template and its configuration name different courses");
        }
        String course = templateCourse != null ? templateCourse : configCourse;
        ReportConfigDto copy = ReportConfigDto.builder()
                .courseId(course)
                .metrics(orEmpty(config.getMetrics()))
                .groupBy(orEmpty(config.getGroupBy()))
                .riskLevels(orEmpty(config.getRiskLevels()))
                .from(config.getFrom())
                .to(config.getTo())
                .build();
        return ReportTemplateDto.builder()
                .name(request.getName().trim())
                .courseId(course)
                .config(copy)
                .favorite(request.isFavorite())
                .build();
    }

    /**
     * Trims a course identifier. Null stays null (the platform).
     *
     * @param courseId the course as received
     * @return the course, or null for the platform
     */
    private static String cleanCourse(String courseId) {
        if (courseId == null) {
            return null;
        }
        if (courseId.isBlank()) {
            throw new IllegalArgumentException("The course must not be blank: use null for the platform");
        }
        return courseId.trim();
    }

    /**
     * Turns a missing list into an empty one.
     *
     * @param values the list as received
     * @param <T> the type of its elements
     * @return the same list, or an empty one
     */
    private static <T> List<T> orEmpty(List<T> values) {
        return values == null ? List.of() : values;
    }
}
