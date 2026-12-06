package com.utn.socialnotifications.notifications.templates.repository;

import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * JPA adapter of {@link NotificationTemplateRepository}. Delegates to Spring
 * Data and converts rows with {@link NotificationTemplateMapper}.
 */
@Repository
@Transactional(readOnly = true)
public class JpaNotificationTemplateRepository implements NotificationTemplateRepository {

    /** Spring Data repository. */
    private final NotificationTemplateJpaRepository jpaRepository;

    /** Domain/row converter. */
    private final NotificationTemplateMapper mapper;

    /**
     * Creates the adapter.
     *
     * @param repository Spring Data repository.
     * @param templateMapper domain/row converter.
     */
    public JpaNotificationTemplateRepository(final NotificationTemplateJpaRepository repository,
                                             final NotificationTemplateMapper templateMapper) {
        this.jpaRepository = repository;
        this.mapper = templateMapper;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public NotificationTemplate save(final NotificationTemplate template) {
        NotificationTemplateEntity saved = jpaRepository.save(mapper.toEntity(template));
        return mapper.toDomain(saved);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<NotificationTemplate> findById(final String templateId, final int version) {
        return jpaRepository.findById(new NotificationTemplateId(templateId, version)).map(mapper::toDomain);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<NotificationTemplate> findApprovedByEventType(final String eventType) {
        return jpaRepository.findByEventTypeAndStatus(eventType, TemplateStatus.APROBADA).map(mapper::toDomain);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<NotificationTemplate> listVersions(final String templateId) {
        return jpaRepository.findByTemplateIdOrderByVersionAsc(templateId).stream()
                .map(mapper::toDomain)
                .toList();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<NotificationTemplate> findLatestVersions() {
        return jpaRepository.findLatestVersions().stream()
                .map(mapper::toDomain)
                .toList();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<NotificationTemplate> findAllApproved() {
        return jpaRepository.findByStatus(TemplateStatus.APROBADA).stream()
                .map(mapper::toDomain)
                .toList();
    }
}
