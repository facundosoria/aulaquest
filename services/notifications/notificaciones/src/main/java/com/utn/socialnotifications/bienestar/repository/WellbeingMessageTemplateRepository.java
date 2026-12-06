package com.utn.socialnotifications.bienestar.repository;

import com.utn.socialnotifications.bienestar.model.WellbeingMessageTemplate;
import com.utn.socialnotifications.bienestar.model.WellbeingMessageTemplateId;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository for the profile message catalog.
 */
public interface WellbeingMessageTemplateRepository
        extends JpaRepository<WellbeingMessageTemplate, WellbeingMessageTemplateId> {

    /**
     * Finds the active variants of one key, in variant order.
     *
     * @param templateKey template key.
     * @return active variants.
     */
    List<WellbeingMessageTemplate> findByTemplateKeyAndActiveTrueOrderByVariantAsc(String templateKey);
}
