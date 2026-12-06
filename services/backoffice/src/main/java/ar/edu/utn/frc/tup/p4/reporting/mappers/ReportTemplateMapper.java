package ar.edu.utn.frc.tup.p4.reporting.mappers;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportTemplateDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ReportTemplate;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.IOException;

// The entity keeps the definition as a JSON document instead of the DTO, so
// the entities package does not depend on the DTOs. The owner is never read
// from the request: the caller sets it.
/**
 * Mapper component between the saved templates and their DTO (US-15).
 */
@Component
@RequiredArgsConstructor
public class ReportTemplateMapper {

    /** Converts the definition to and from the JSON document. */
    private final ObjectMapper objectMapper;

    /**
     * Builds a new entity from a template, for the given owner.
     *
     * @param ownerId user who owns the template
     * @param template the template as received, with the course already normalized
     * @return the entity, without id
     */
    public ReportTemplate toEntity(String ownerId, ReportTemplateDto template) {
        ReportTemplate entity = new ReportTemplate();
        entity.setOwnerId(ownerId);
        apply(entity, template);
        return entity;
    }

    /**
     * Replaces the definition of an entity with the one of a template. The id
     * and the owner never change.
     *
     * @param entity the entity to change
     * @param template the new definition
     */
    public void apply(ReportTemplate entity, ReportTemplateDto template) {
        entity.setName(template.getName());
        entity.setCourseId(template.getCourseId());
        entity.setFavorite(template.isFavorite());
        entity.setConfig(objectMapper.valueToTree(template.getConfig()));
    }

    // Throws IllegalStateException when the stored definition can no longer
    // be read, e.g. because it names a metric that left the allow-list.
    /**
     * Maps an entity to its DTO.
     *
     * @param entity the saved template
     * @return the DTO, with the definition rebuilt from its JSON document
     */
    public ReportTemplateDto toDto(ReportTemplate entity) {
        return ReportTemplateDto.builder()
                .id(entity.getId())
                .name(entity.getName())
                .courseId(entity.getCourseId())
                .config(readConfig(entity))
                .favorite(entity.isFavorite())
                .build();
    }

    // A field this version does not know is ignored, so a template saved by a
    // newer version still reads. A value outside the allow-list (an enum that
    // left it) is never ignored: it fails, so nobody runs a stale metric.
    /**
     * Rebuilds the definition of a template from its JSON document.
     *
     * @param entity the saved template
     * @return the definition
     */
    private ReportConfigDto readConfig(ReportTemplate entity) {
        try {
            return objectMapper.readerFor(ReportConfigDto.class)
                    .without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .readValue(entity.getConfig());
        } catch (IOException e) {
            throw new IllegalStateException("The stored definition of template " + entity.getId()
                    + " cannot be read", e);
        }
    }
}
