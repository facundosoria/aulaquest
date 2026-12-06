package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.ReadableContent;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.services.ContentReadPort;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;
import java.util.UUID;

/** HU15, CI-53: lee la version fija de HU14, incluso si el banco cambia. */
@Service
@RequiredArgsConstructor
public class JpaContentReader implements ContentReadPort {
    /** Contenidos compuestos. */
    private final ContentRepository contents;
    /** Convierte el JSON de HU12 a las proyecciones. */
    private final JsonMapper mapper;

    /**
     * Proyecta las versiones fijas dentro de una transaccion de lectura.
     * @param contentId identificador del contenido compuesto
     * @return proyeccion interna con criterio para filtrar segun rol
     */
    @Override
    @Transactional(readOnly = true)
    public ReadableContent read(final UUID contentId) {
        final var content = contents.findById(contentId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe el contenido"));
        return new ReadableContent(contentId, content.getAuthorId(), content.getGradeScale(),
                content.getQuizMode(), content.getItems().stream().map(item -> {
            final var version = item.getItemVersion();
            return new ReadableContent.Question(version.getId(), version.getStatement(), version.getType().name(),
                    item.getPoints(), mapper.readTree(version.getPayload()), mapper.readTree(version.getCriterion()),
                    item.getDrawRule() == null ? null : item.getDrawRule().getRuleNumber());
        }).toList(), content.getPresentationMode(), content.getNavigation(), content.getLevelKind(),
                content.getChallengeId(), content.isShuffleQuestions(), content.isShowCorrection(),
                content.getDrawRules().stream()
                        .filter(rule -> !rule.isDeleted())
                        .map(rule -> new ReadableContent.DrawRule(rule.getRuleNumber(), rule.getDrawCount(),
                                rule.getDistributionMode()))
                        .toList());
    }
}
