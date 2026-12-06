package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.templates.BaseTemplateDto;
import ar.edu.utn.frc.tup.p4.mappers.BaseTemplateMapper;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.services.BaseTemplateService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Implementation of BaseTemplateService.
 */
@Service
@RequiredArgsConstructor
public class BaseTemplateServiceImpl implements BaseTemplateService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(BaseTemplateServiceImpl.class);

    /**
     * Repository for base templates.
     */
    private final BaseTemplateRepository baseTemplateRepository;

    /**
     * Mapper for building the professor-facing template DTOs.
     */
    private final BaseTemplateMapper baseTemplateMapper;

    /**
     * Hides the AI credits template while its flag is off, since such an
     * offer could not be published.
     */
    private final AiCreditsPolicy aiCreditsPolicy;

    /**
     * {@inheritDoc}
     *
     * <p>Robot skin templates are left out: the system creates those
     * offers itself.</p>
     */
    @Override
    @Transactional(readOnly = true)
    public List<BaseTemplateDto> getActiveTemplates() {
        List<BaseTemplateDto> templates = baseTemplateRepository.findByActiveTrueAndDeletedFalseOrderByIdAsc().stream()
                .filter(template -> aiCreditsPolicy.isEnabled() || template.getItemType() != ItemType.AI_CREDITS)
                .filter(template -> template.getItemType() != ItemType.ROBOT_SKIN)
                .map(baseTemplateMapper::toDto)
                .toList();
        LOGGER.debug("Listing {} active base templates", templates.size());
        return templates;
    }
}
