package ar.edu.utn.frc.tup.p4.events;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuracion de los eventos que publicamos al bus de la plataforma.
 *
 * <p>Los nombres copian a los del G05 a proposito: el motor ve a los dos
 * correctores como una sola cosa. El topico es {@code challenges.events} (contratos-kafka v13);
 * el topico y los tipos quedan configurables.</p>
 */
@Getter
@Setter
@NoArgsConstructor
@Component
@ConfigurationProperties(prefix = "app.events")
public class PlatformEventProperties {

    /** El topico del bus, el mismo que usa el G05. */
    private String topic = "challenges.events";

    /** Quien publica: nuestro serviceId. */
    private String producer = "theoretical-challenge-service";

    /** La nota final de un intento, espejo de la del G05. */
    private String challengeCorrectedEventType = "CHALLENGE_CORRECTED";

    /**
     * HU54: cambio de una nota que el motor ya tenia; se publica como los demas eventos (contrato v0.5, §5.1).
     */
    private String gradeRectifiedEventType = "CHALLENGE_GRADE_RECTIFIED";

    /** El alumno entrego: el intento quedo congelado. */
    private String attemptFinalizedEventType = "ATTEMPT_FINALIZED";

    /** El contenido de un desafio quedo completo, espejo de PRACTICAL_CONTENT_PERSISTED. */
    private String theoreticalContentPersistedEventType = "THEORETICAL_CONTENT_PERSISTED";

    /** HU66: el motor vencio un intento; nombre a acordar con el motor y el G05. */
    private String attemptExpiredEventType = "ATTEMPT_EXPIRED";

    /**
     * HU82: el motor cerro un intento sin veredicto. Solo nos importa con {@code closureReason}
     * {@code EXPIRED} de un contenido teorico: vencio el plazo de correccion manual.
     */
    private String challengeAbortedEventType = "CHALLENGE_ABORTED";

    /** HU51 (CI-54): el topico del dominio Cursos (Tema 02), del que se lee el archivado de cohortes. */
    private String coursesTopic = "courses.events";

    /** HU51 (CI-54): Cursos archivo una cohorte (contratos-kafka v11, §4.7). */
    private String courseCohortArchivedEventType = "COURSE_COHORT_ARCHIVED";

    /**
     * HU51 (CI-54): el {@code producer} de Cursos (Tema 02), el unico que puede archivar una cohorte. Es el que
     * nombra contratos-kafka v13 (§4.7); queda configurable como el resto del bus.
     */
    private String coursesProducer = "tema-02-cursos-matricula";

    /** HU66: si se escucha el topico de la plataforma. Apagado sin broker alcanzable. */
    private Consumer consumer = new Consumer();

    /** Como se vacia el outbox hacia Kafka. */
    private Publisher publisher = new Publisher();

    /**
     * El envio del outbox a Kafka.
     */
    @Getter
    @Setter
    public static class Publisher {

        /** Cuantas filas se envian por vuelta como maximo. */
        private static final int DEFAULT_BATCH_SIZE = 50;

        /** Desde cuantos fallos se alerta sin abandonar la entrega (contrato v0.5, §5). */
        private static final int DEFAULT_MAX_ATTEMPTS = 10;

        /** Cuantos segundos se espera el acuse del broker por cada fila. */
        private static final int DEFAULT_SEND_TIMEOUT_SECONDS = 10;

        /** Si esta apagado solo se escriben las filas; no se habla con Kafka. */
        private boolean enabled;

        /** Filas por vuelta. */
        private int batchSize = DEFAULT_BATCH_SIZE;

        /** Umbral de alerta; no limita los reintentos. */
        private int maxAttempts = DEFAULT_MAX_ATTEMPTS;

        /** Espera del acuse del broker, en segundos. */
        private int sendTimeoutSeconds = DEFAULT_SEND_TIMEOUT_SECONDS;
    }

    /**
     * El consumo del topico de la plataforma (HU66).
     */
    @Getter
    @Setter
    public static class Consumer {

        /** Si esta apagado no se crea el listener y no se habla con Kafka. */
        private boolean enabled;
    }
}
