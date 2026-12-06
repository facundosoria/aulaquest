package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.AiUnavailableReason;
import ar.edu.utn.frc.tup.p4.models.ReanalysisStatus;
import ar.edu.utn.frc.tup.p4.models.SuggestionStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * El id anonimo de una pregunta que espera la correccion de un profesor (HU36).
 *
 * <p>La nota no vive aca sino en {@code evaluation_item} (HU33): esta fila solo le da a cada
 * pregunta {@code PENDING} el id que ve el profesor. El id de {@code evaluation_item} es
 * correlativo y delataria que dos respuestas son del mismo alumno; este es un UUID al azar
 * que no deriva del intento ni del alumno (HU56, CI-75).</p>
 *
 * <p>HU91 - Tambien guarda la sugerencia del Tema 07 para la respuesta. La sugerencia no es una
 * nota: no toca {@code evaluation_item}, asi la pregunta sigue {@code PENDING} hasta que el
 * profesor confirma.</p>
 *
 * <p>HU96 - {@link DynamicUpdate}: la HU91 guarda la sugerencia sin bloquear la evaluacion y la HU96 pone
 * sus marcas con la evaluacion bloqueada. Escribiendo solo las columnas que cambio cada una, una
 * entidad cargada antes por la HU91 no vuelve a {@code null} las marcas de la HU96, ni al reves.</p>
 */
@Entity
@DynamicUpdate
@Table(
        name = "manual_correction",
        schema = "teoricos",
        uniqueConstraints = @UniqueConstraint(name = "uq_manual_correction", columnNames = "evaluation_item_id")
)
@Getter
@NoArgsConstructor
public class ManualCorrectionEntity extends SoftDeletable {

    /** HU91 - Quien sugiere: el corrector de preguntas abiertas del Tema 07 (HU91-CA1). */
    public static final String SUGGESTION_SOURCE_LLM = "LLM_SERVICE";

    /** Longitud maxima del identificador del profesor, igual que {@code contents.author_id}. */
    private static final int TEACHER_ID_LENGTH = 64;

    /** Longitud de {@code suggestion_status}, igual que {@code suggestion_statuses.code}. */
    private static final int SUGGESTION_STATUS_LENGTH = 16;

    /** Longitud del motivo de la sugerencia, tal como lo manda el Tema 07. */
    private static final int SUGGESTION_REASON_LENGTH = 64;

    /** Longitud del origen de la sugerencia. */
    private static final int SUGGESTION_SOURCE_LENGTH = 32;

    /** Largo de {@code suggestion_unavailable_reason}, el de {@code teoricos.ai_unavailable_reasons.code}. */
    private static final int UNAVAILABLE_REASON_LENGTH = 32;

    /** El identificador que el profesor usa para corregir; lo asigna la aplicacion. */
    @Id
    private UUID id;

    /** La fila de {@code evaluation_item} que guarda la nota de esta pregunta. */
    @Column(name = "evaluation_item_id", nullable = false, updatable = false)
    private Long evaluationItemId;

    /** Desde cuando espera; la cola se ordena por este instante (CI-76). */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** El profesor que puso la nota. */
    @Column(name = "corrected_by", length = TEACHER_ID_LENGTH)
    private String correctedBy;

    /** Cuando se asento la nota (CI-76). */
    @Column(name = "corrected_at")
    private Instant correctedAt;

    /** HU91 - En que punto esta la sugerencia; {@code null} si la respuesta se encolo antes de HU91. */
    @Enumerated(EnumType.STRING)
    @Column(name = "suggestion_status", length = SUGGESTION_STATUS_LENGTH)
    private SuggestionStatus suggestionStatus;

    /**
     * HU91 - Cuando se pidio la sugerencia por primera vez, o se decidio no pedirla (CI-76). No cambia con
     * los reintentos: de aca se cuenta el plazo para rendirse.
     */
    @Column(name = "suggestion_requested_at")
    private Instant suggestionRequestedAt;

    /** HU91 - El ultimo intento del barrido, o {@code null} si todavia no se intento. Ordena los reintentos. */
    @Column(name = "suggestion_attempted_at")
    private Instant suggestionAttemptedAt;

    /** HU91 - Si el Tema 07 sugiere que la respuesta es correcta. */
    @Column(name = "suggestion_correct")
    private Boolean suggestionCorrect;

    /** HU91 - El motivo ({@code review_reason}) tal como llego, aunque sea un valor desconocido. */
    @Column(name = "suggestion_reason", length = SUGGESTION_REASON_LENGTH)
    private String suggestionReason;

    /** HU91 - Quien sugirio: {@link #SUGGESTION_SOURCE_LLM}. */
    @Column(name = "suggestion_source", length = SUGGESTION_SOURCE_LENGTH)
    private String suggestionSource;

    /** HU91 - Si la respuesta parece traer instrucciones dirigidas a un modelo. Solo para el profesor. */
    @Column(name = "suggestion_suspect")
    private Boolean suggestionSuspect;

    /** HU91 - Terminos hallados y faltantes, cobertura y version del corrector. Solo para el profesor. */
    @Column(name = "suggestion_detail")
    @JdbcTypeCode(SqlTypes.JSON)
    private String suggestionDetail;

    /** HU91 - Cuando llego la sugerencia (CI-76). */
    @Column(name = "suggested_at")
    private Instant suggestedAt;

    /**
     * Avisos de IA - El ultimo motivo por el que la IA no corrigio: se registra en cada intento fallido, queda al
     * rendirse (sin sugerencia o con la de terminos clave) y se borra cuando llega una sugerencia. Nunca el motivo
     * interno del modelo (D20).
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "suggestion_unavailable_reason", length = UNAVAILABLE_REASON_LENGTH)
    private AiUnavailableReason suggestionUnavailableReason;

    /** HU96 - Cuando se escribio el preaviso que incluyo esta respuesta (CI-76). */
    @Column(name = "pre_notice_sent_at")
    private Instant preNoticeSentAt;

    /** HU96 - El {@code event_id} del preaviso, o {@code null} si no se pudo escribir (destinatario invalido). */
    @Column(name = "pre_notice_event_id")
    private UUID preNoticeEventId;

    /** HU96 - Cuando vencio el plazo del profesor y la respuesta paso a manos de la IA (CI-76). */
    @Column(name = "handed_to_ai_at")
    private Instant handedToAiAt;

    /** HU96 - Cuando se escribio el aviso de traspaso que incluyo esta respuesta (CI-76). */
    @Column(name = "handoff_notice_sent_at")
    private Instant handoffNoticeSentAt;

    /** HU96 - El {@code event_id} del aviso de traspaso, o {@code null} si no se pudo escribir. */
    @Column(name = "handoff_notice_event_id")
    private UUID handoffNoticeEventId;

    /** HU121 - La devolucion que confirmo el docente: lo unico de la correccion que ve el alumno. */
    @Column(name = "teacher_feedback")
    private String teacherFeedback;

    /** HU121 - Si la nota se asento aceptando una sugerencia con {@code ai_outcome: APPLIED}. */
    @Column(name = "ai_assisted", nullable = false)
    private boolean aiAssisted;

    /**
     * Re-analisis - En que punto esta el ultimo re-analisis pedido; {@code null} si nunca se pidio o se descarto. Es
     * aparte de {@link #suggestionStatus}: mientras se re-analiza, la sugerencia anterior sigue igual.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "reanalysis_status", length = SUGGESTION_STATUS_LENGTH)
    private ReanalysisStatus reanalysisStatus;

    /**
     * Re-analisis - Cuantos descontaron del tope: cada pedido suma uno y un {@code not_applied} lo devuelve
     * (contrato comun, 2026-11-10).
     */
    @Column(name = "reanalysis_count", nullable = false)
    private int reanalysisCount;

    /**
     * Re-analisis - El numero de la clave de idempotencia del ultimo pedido
     * ({@code evaluation_item:{id}:reanalysis:{n}}). Solo sube, a diferencia de {@link #reanalysisCount}: asi
     * ningun pedido reusa la clave de otro.
     */
    @Column(name = "reanalysis_sequence", nullable = false)
    private int reanalysisSequence;

    /** Re-analisis - Cuando se pidio el ultimo (CI-76); de aca se cuenta el plazo para rendirse. */
    @Column(name = "reanalysis_requested_at")
    private Instant reanalysisRequestedAt;

    /** Re-analisis - El ultimo intento del barrido, o {@code null} si todavia no se intento. Ordena los reintentos. */
    @Column(name = "reanalysis_attempted_at")
    private Instant reanalysisAttemptedAt;

    /** Re-analisis - El profesor que pidio el ultimo. */
    @Column(name = "reanalysis_requested_by", length = TEACHER_ID_LENGTH)
    private String reanalysisRequestedBy;

    /** Re-analisis - La aclaracion del profesor para la IA, ya recortada. Nunca va a un log ni al alumno. */
    @Column(name = "reanalysis_context")
    private String reanalysisContext;

    /**
     * Crea la entrada de la cola de una pregunta recien cerrada.
     *
     * @param correctionId     el identificador que va a ver el profesor
     * @param ofEvaluationItem la fila de {@code evaluation_item} que espera nota
     * @param waitingSince     el instante en que la entrega cerro
     */
    public ManualCorrectionEntity(final UUID correctionId, final Long ofEvaluationItem, final Instant waitingSince) {
        this.id = correctionId;
        this.evaluationItemId = ofEvaluationItem;
        this.createdAt = waitingSince;
    }

    /**
     * Registra quien corrigio y cuando. Solo la primera vez: repetir la misma nota no cambia
     * al autor de la correccion.
     *
     * <p>Review PR #209: con nota, un re-analisis en curso ya no sirve y se descarta aca mismo, en la transaccion de
     * la correccion, para que la cola no lo muestre en {@code REQUESTED} hasta la proxima vuelta del barrido.</p>
     *
     * @param teacher el profesor que corrige
     * @param at      el instante de la correccion
     */
    public void markCorrected(final String teacher, final Instant at) {
        if (isReanalysisInProgress()) {
            discardReanalysis();
        }
        if (correctedBy == null) {
            this.correctedBy = teacher;
            this.correctedAt = at;
        }
    }

    /**
     * HU121 - Registra la devolucion que ve el alumno y si la decision fue con ayuda de la IA. Cada decision del
     * docente reemplaza la anterior; una recorreccion sin devolucion conserva la que ya habia.
     *
     * @param feedback   la devolucion, o {@code null} para conservar la anterior
     * @param assisted   si se asento aceptando una sugerencia aplicada por la IA, o {@code null} para conservarlo
     */
    public void recordFeedback(final String feedback, final Boolean assisted) {
        if (feedback != null && !feedback.isBlank()) {
            this.teacherFeedback = feedback.strip();
        }
        if (assisted != null) {
            this.aiAssisted = assisted;
        }
    }

    /**
     * HU96 - Marca que esta respuesta ya entro en un preaviso. Solo la primera vez (HU96-CA4).
     *
     * @param at      el instante del aviso
     * @param eventId el {@code event_id} del aviso, o {@code null} si no se pudo escribir
     */
    public void markPreNoticeSent(final Instant at, final UUID eventId) {
        if (preNoticeSentAt == null) {
            this.preNoticeSentAt = at;
            this.preNoticeEventId = eventId;
        }
    }

    /**
     * HU96-CA2 - Marca que vencio el plazo del profesor y la respuesta paso a manos de la IA. Solo la
     * primera vez.
     *
     * @param at el instante del traspaso
     */
    public void markHandedToAi(final Instant at) {
        if (handedToAiAt == null) {
            this.handedToAiAt = at;
        }
    }

    /**
     * HU96 - Marca que esta respuesta ya entro en un aviso de traspaso. Solo la primera vez (HU96-CA4).
     *
     * @param at      el instante del aviso
     * @param eventId el {@code event_id} del aviso, o {@code null} si no se pudo escribir
     */
    public void markHandoffNoticeSent(final Instant at, final UUID eventId) {
        if (handoffNoticeSentAt == null) {
            this.handoffNoticeSentAt = at;
            this.handoffNoticeEventId = eventId;
        }
    }

    /**
     * HU91 - Marca que hay que pedir la sugerencia. Se llama una sola vez, al encolar: los reintentos
     * quedan en {@link #recordAttempt}.
     *
     * @param at el instante del primer pedido
     */
    public void requestSuggestion(final Instant at) {
        this.suggestionStatus = SuggestionStatus.REQUESTED;
        this.suggestionRequestedAt = at;
    }

    /**
     * Vuelve a pedir la sugerencia porque cambio lo que se le manda al Tema 07 (los terminos del profesor o los
     * contenidos del cuestionario). La anterior se descarta: se corrigio con otros terminos. El barrido la pide
     * de nuevo con la clave de la revision nueva.
     *
     * @param at el instante del pedido
     */
    public void requestSuggestionAgain(final Instant at) {
        markSuggestionUnavailable();
        // Es un pedido nuevo: el motivo de la falla anterior ya no dice nada de este.
        recordUnavailableReason(null);
        requestSuggestion(at);
    }

    /**
     * HU91 - Registra un intento que no dejo sugerencia (409 o una falla al guardar), para que el barrido
     * pase a las demas respuestas y la reintente despues.
     *
     * @param at el instante del intento
     */
    public void recordAttempt(final Instant at) {
        this.suggestionAttemptedAt = at;
    }

    /**
     * Avisos de IA - Registra por que fallo el ultimo intento, para mostrarlo si el barrido se rinde. Un {@code 409}
     * no es una falla y no lo llama.
     *
     * @param reason el motivo del intento, o {@code null} para borrarlo (llego una sugerencia o se pide de nuevo)
     */
    public void recordUnavailableReason(final AiUnavailableReason reason) {
        this.suggestionUnavailableReason = reason;
    }

    /**
     * HU91-CA3 - Como {@link #markSuggestionUnavailable()}, con el motivo de la falla que no se reintenta.
     *
     * @param reason por que no hay correccion de la IA
     */
    public void markSuggestionUnavailable(final AiUnavailableReason reason) {
        markSuggestionUnavailable();
        this.suggestionUnavailableReason = reason;
    }

    /**
     * HU91 - Si ya paso el plazo para seguir reintentando, contado desde el primer pedido.
     *
     * @param now     el instante actual
     * @param giveUp  cuanto se reintenta como maximo
     * @return {@code true} si hay que rendirse
     */
    public boolean gaveUpAt(final Instant now, final Duration giveUp) {
        return suggestionRequestedAt != null && !now.isBefore(suggestionRequestedAt.plus(giveUp));
    }

    /**
     * HU91 (D3) - La pregunta no viene del generador: queda en la cola sin pedirle nada al Tema 07.
     *
     * @param at el instante en que se decidio
     */
    public void markWithoutOrigin(final Instant at) {
        this.suggestionStatus = SuggestionStatus.NO_ORIGIN;
        this.suggestionRequestedAt = at;
    }

    /**
     * HU91-CA3 - El Tema 07 fallo: la respuesta queda en la cola manual, sin sugerencia. Si habia un respaldo sin
     * IA guardado (una falla no reintentable despues de un {@code AiUnavailable}), se borra:
     * {@code ck_manual_correction_suggestion} no admite datos de sugerencia con {@code UNAVAILABLE}, y en la base
     * "sin sugerencia" es {@code null}: no hay otro valor que lo signifique.
     */
    @SuppressWarnings("PMD.NullAssignment")
    public void markSuggestionUnavailable() {
        this.suggestionStatus = SuggestionStatus.UNAVAILABLE;
        this.suggestionCorrect = null;
        this.suggestionReason = null;
        this.suggestionSuspect = null;
        this.suggestionDetail = null;
        // La base ya los exige en null fuera de SUGGESTED; desde una sugerida (llm 4.109.0) hay que limpiarlos.
        this.suggestionSource = null;
        this.suggestedAt = null;
        // Avisos de IA: sin motivo registrado (un 409 o una falla al guardar hasta rendirse) es una falla tecnica.
        if (this.suggestionUnavailableReason == null) {
            this.suggestionUnavailableReason = AiUnavailableReason.TECHNICAL;
        }
    }

    /**
     * HU91-CA1 - Guarda la sugerencia del Tema 07 con su motivo y su origen.
     *
     * @param correct si sugiere que la respuesta es correcta
     * @param reason  el {@code review_reason} tal como llego
     * @param suspect si la respuesta parece traer instrucciones dirigidas a un modelo
     * @param detail  los terminos, la cobertura y la version del corrector, como JSON
     * @param at      el instante en que llego
     */
    public void recordSuggestion(final boolean correct, final String reason, final boolean suspect,
                                 final String detail, final Instant at) {
        this.suggestionStatus = SuggestionStatus.SUGGESTED;
        this.suggestionCorrect = correct;
        // Un motivo nuevo del Tema 07 se muestra como "revisar": recortarlo no cambia lo que ve el profesor,
        // y un valor mas largo que la columna haria fallar el guardado en cada vuelta.
        this.suggestionReason = reason.length() > SUGGESTION_REASON_LENGTH
                ? reason.substring(0, SUGGESTION_REASON_LENGTH) : reason;
        this.suggestionSource = SUGGESTION_SOURCE_LLM;
        this.suggestionSuspect = suspect;
        this.suggestionDetail = detail;
        this.suggestedAt = at;
        recordUnavailableReason(null);
    }

    /**
     * HU91 (respaldo lexico) - Guarda el resultado sin IA que trajo el Tema 07 cuando la IA fallo, sin que sea
     * todavia una sugerencia: el estado sigue {@code REQUESTED} y {@code suggested_at} queda vacio, asi nada lo lee
     * como sugerencia mientras la IA se reintenta. Si la IA responde, {@link #recordSuggestion} lo pisa; si no,
     * {@link #promoteFallback} lo convierte en la sugerencia al rendirse.
     *
     * @param correct si el resultado sin IA dice que es correcta
     * @param reason  el {@code review_reason} tal como llego
     * @param suspect si la respuesta parece traer instrucciones dirigidas a un modelo
     * @param detail  los terminos y la cobertura como JSON
     */
    public void keepFallback(final boolean correct, final String reason, final boolean suspect, final String detail) {
        this.suggestionCorrect = correct;
        this.suggestionReason = reason.length() > SUGGESTION_REASON_LENGTH
                ? reason.substring(0, SUGGESTION_REASON_LENGTH) : reason;
        this.suggestionSuspect = suspect;
        this.suggestionDetail = detail;
    }

    /**
     * HU91 (respaldo lexico) - Si hay un respaldo guardado y todavia no es la sugerencia.
     *
     * @return {@code true} con el estado {@code REQUESTED} y un resultado sin IA guardado
     */
    public boolean hasFallback() {
        return SuggestionStatus.REQUESTED == suggestionStatus && suggestionCorrect != null && suggestionReason != null
                && suggestionDetail != null;
    }

    /**
     * HU91 (respaldo lexico) - Al rendirse, el respaldo pasa a ser la sugerencia (la IA no pudo corregir).
     *
     * @param at el instante en que se rindio
     */
    public void promoteFallback(final Instant at) {
        this.suggestionStatus = SuggestionStatus.SUGGESTED;
        this.suggestionSource = SUGGESTION_SOURCE_LLM;
        this.suggestedAt = at;
    }

    /**
     * HU91 - Si la respuesta tiene una sugerencia guardada.
     *
     * @return {@code true} solo en {@link SuggestionStatus#SUGGESTED}
     */
    public boolean hasSuggestion() {
        return SuggestionStatus.SUGGESTED == suggestionStatus;
    }

    /**
     * Re-analisis - Marca que el profesor pidio un re-analisis. Suma uno al tope y a la secuencia, que da la clave
     * del pedido, y no toca la sugerencia: la anterior se sigue mostrando hasta que llegue una valida.
     *
     * @param teacher el profesor que lo pide
     * @param context la aclaracion para la IA ya recortada, o {@code null} si no mando ninguna
     * @param at      el instante del pedido
     */
    @SuppressWarnings("PMD.NullAssignment")
    public void requestReanalysis(final String teacher, final String context, final Instant at) {
        this.reanalysisCount++;
        this.reanalysisSequence++;
        this.reanalysisStatus = ReanalysisStatus.REQUESTED;
        this.reanalysisRequestedAt = at;
        this.reanalysisAttemptedAt = null;
        this.reanalysisRequestedBy = teacher;
        this.reanalysisContext = context;
    }

    /**
     * Re-analisis - Registra un intento que no dejo resultado, para que el barrido lo reintente despues.
     *
     * @param at el instante del intento
     */
    public void recordReanalysisAttempt(final Instant at) {
        this.reanalysisAttemptedAt = at;
    }

    /**
     * Re-analisis - Si ya paso el plazo para seguir reintentando, contado desde el pedido.
     *
     * @param now    el instante actual
     * @param giveUp cuanto se reintenta como maximo
     * @return {@code true} si hay que rendirse
     */
    public boolean reanalysisGaveUpAt(final Instant now, final Duration giveUp) {
        return reanalysisRequestedAt != null && !now.isBefore(reanalysisRequestedAt.plus(giveUp));
    }

    /**
     * Re-analisis - Llego un resultado valido: reemplaza la sugerencia, igual que {@link #recordSuggestion}, y deja
     * el re-analisis terminado.
     *
     * @param correct si sugiere que la respuesta es correcta
     * @param reason  el {@code review_reason} tal como llego
     * @param suspect si la respuesta parece traer instrucciones dirigidas a un modelo
     * @param detail  el detalle de la sugerencia, como JSON
     * @param at      el instante en que llego
     */
    public void completeReanalysis(final boolean correct, final String reason, final boolean suspect,
                                   final String detail, final Instant at) {
        recordSuggestion(correct, reason, suspect, detail, at);
        endReanalysis(ReanalysisStatus.COMPLETED);
    }

    /** Re-analisis - Fallo: se conserva la sugerencia anterior tal como estaba. */
    public void failReanalysis() {
        endReanalysis(ReanalysisStatus.FAILED);
    }

    /**
     * Re-analisis - El Tema 07 no aplico IA ({@code not_applied}): termina en {@link ReanalysisStatus#NOT_APPLIED} y no
     * en {@code FAILED}, conserva la sugerencia anterior como {@link #failReanalysis} y devuelve el pedido al tope
     * (contrato comun, 2026-11-10). La secuencia no baja: el pedido siguiente usa una clave nueva y el Tema 07 no
     * repite el resultado guardado de esta.
     */
    public void failReanalysisWithoutCharge() {
        endReanalysis(ReanalysisStatus.NOT_APPLIED);
        if (reanalysisCount > 0) {
            this.reanalysisCount--;
        }
    }

    /**
     * Re-analisis - La respuesta dejo de esperar (tiene nota, vencio o paso a la IA): el pedido se olvida sin tocar
     * la sugerencia. La cuenta queda, porque ese pedido ya uso su clave.
     */
    public void discardReanalysis() {
        endReanalysis(null);
    }

    // Review PR #209: la aclaracion es texto privado del profesor y solo sirve mientras el pedido esta en curso; al
    // terminar (bien, mal o descartado) ya no se va a mandar, asi que no se guarda. Sin estado es "descartado".
    @SuppressWarnings("PMD.NullAssignment")
    private void endReanalysis(final ReanalysisStatus outcome) {
        this.reanalysisStatus = outcome;
        this.reanalysisContext = null;
    }

    /**
     * Re-analisis - Si hay uno en curso.
     *
     * @return {@code true} con el estado {@link ReanalysisStatus#REQUESTED}
     */
    public boolean isReanalysisInProgress() {
        return ReanalysisStatus.REQUESTED == reanalysisStatus;
    }

}
