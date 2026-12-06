package ar.edu.utn.frc.tup.p4.events;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

/**
 * HU51 (CI-54): escucha el topico de Cursos ({@code courses.events}) para proyectar las cohortes archivadas.
 *
 * <p>Apagado por defecto con el mismo interruptor que {@link PlatformEventListener}: sin broker alcanzable un
 * bootstrap que no resuelve puede frenar el arranque. Sin el, ninguna cohorte figura archivada y no se bloquea
 * ninguna edicion. La suscripcion existe solo para esto (riesgo aceptado de la HU).</p>
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.events.consumer.enabled", havingValue = "true")
public class CourseLifecycleListener {

    /** Lo que hace el trabajo; aca solo se recibe. */
    private final CourseCohortArchivedHandler handler;

    /**
     * Cada mensaje del topico de Cursos, como texto.
     *
     * <p>HU112: the {@code organization_id} header, if Courses sends it, goes with the envelope.</p>
     *
     * @param value        el sobre en JSON
     * @param organization the {@code organization_id} header, or {@code null}
     */
    @KafkaListener(topics = "${app.events.courses-topic}", groupId = "${spring.application.name}")
    public void onMessage(@Payload final String value,
                          @Header(name = OutboxEventPublisher.ORGANIZATION_HEADER, required = false)
                          final String organization) {
        handler.handle(value, organization);
    }
}
