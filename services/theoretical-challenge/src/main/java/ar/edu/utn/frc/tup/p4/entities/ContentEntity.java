package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.ContentOwnerType;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.DistributionMode;
import ar.edu.utn.frc.tup.p4.models.LevelKind;
import ar.edu.utn.frc.tup.p4.models.NavigationMode;
import ar.edu.utn.frc.tup.p4.models.PresentationMode;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * CI-76 - Las marcas temporales se modelan como Instant y persisten como timestamptz.
 *
 * <p>Un contenido teorico ya compuesto (HU14): la lista ordenada de versiones de
 * pregunta que el G09 le va a presentar al alumno, con el puntaje total y el
 * modo de correccion que el servicio calculo al componerlo.</p>
 *
 * <p>El id lo asigna la aplicacion y no la base: es el {@code contenidoId} del
 * contrato, tiene que existir antes de responder y no puede ser un correlativo.</p>
 */
@Entity
@Table(name = "contents", schema = "teoricos")
@Getter
@Setter
@NoArgsConstructor
public class ContentEntity extends SoftDeletable {

    /** HU71: la escala de un contenido que no elige ninguna, la misma que el DEFAULT de la columna. */
    public static final int DEFAULT_GRADE_SCALE = 100;

    /** Longitud maxima del identificador de quien compuso, igual que en items. */
    private static final int AUTHOR_ID_LENGTH = 64;

    /** Longitud maxima del nombre del modo de correccion persistido. */
    private static final int CORRECTION_LENGTH = 16;

    /** HU78: longitud de {@code quiz_mode}, la misma que el codigo de {@code quiz_modes}. */
    private static final int QUIZ_MODE_LENGTH = 16;

    /** 3 digitos enteros y 2 decimales: hacen falta los tres enteros para que entre 100,00. */
    private static final int POINTS_PRECISION = 5;

    /** Los 2 decimales que pide CI-69. */
    private static final int POINTS_SCALE = 2;

    /** Longitud maxima del nombre del modo de presentacion persistido (HU74). */
    private static final int PRESENTATION_LENGTH = 16;

    /** Longitud maxima del nombre del modo de navegacion persistido (HU74). */
    private static final int NAVIGATION_LENGTH = 16;

    /** Longitud maxima del nombre del tipo de nivel persistido (HU74). */
    private static final int LEVEL_KIND_LENGTH = 16;

    /** F-01: longitud de {@code owner_type}, la misma que el codigo del enum. */
    private static final int OWNER_TYPE_LENGTH = 16;

    /** F-01: longitud de la revision de origen que guarda una copia, la del contrato de HU89. */
    private static final int SOURCE_VERSION_LENGTH = 100;

    /** El contenidoId del contrato: lo asigna el servicio al componer. */
    @Id
    private UUID id;

    /** HU64: el desafio del motor al que pertenece; el vigente es el ultimo compuesto. */
    @Column(name = "challenge_id")
    private UUID challengeId;

    /**
     * F-01: a quien pertenece el contenido. {@code null} en las filas anteriores a la migracion, que se
     * comportan como {@link ContentOwnerType#TEACHER}.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "owner_type", length = OWNER_TYPE_LENGTH)
    private ContentOwnerType ownerType;

    /**
     * F-01: la cohorte cuando {@link #ownerType} es {@code COHORT}; el profesor cuando es {@code TEACHER}.
     * {@code null} en una fila legacy con autor que no es un UUID.
     */
    @Column(name = "owner_id")
    private UUID ownerId;

    /** F-01: quien creo esta version del contenido, en la organizacion del gateway. */
    @Column(name = "created_by")
    private UUID createdBy;

    /** F-01: quien hizo la ultima edicion sobre esta version del contenido. */
    @Column(name = "last_edited_by")
    private UUID lastEditedBy;

    /** F-01: el desafio del que se copio, solo en una copia. */
    @Column(name = "source_challenge_id", updatable = false)
    private UUID sourceChallengeId;

    /** F-01: la revision del contenido de origen al copiarlo, solo en una copia. */
    @Column(name = "source_version", updatable = false, length = SOURCE_VERSION_LENGTH)
    private String sourceVersion;

    /** F-01: el autor original del contenido copiado, solo en una copia. */
    @Column(name = "source_author_id", updatable = false)
    private UUID sourceAuthorId;

    /**
     * HU112 - The organization that owns the row. Set once, from the validated gateway context or the
     * persisted parent; never from a request body.
     */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** El profesor que lo compuso, el que trajo el gateway. */
    @Column(name = "author_id", nullable = false, length = AUTHOR_ID_LENGTH)
    private String authorId;

    /** La suma de los puntajes de sus preguntas: siempre 100,00 (CI-69). */
    @Column(name = "total_points", nullable = false, precision = POINTS_PRECISION, scale = POINTS_SCALE)
    private BigDecimal totalPoints;

    /**
     * QA H-01: quien cambio la ponderacion de la version vigente mientras esta version anterior tenia un
     * intento abierto. Nulo si no hay nada pendiente.
     */
    @Column(name = "points_sync_requested_by", length = AUTHOR_ID_LENGTH)
    private String pointsSyncRequestedBy;

    /** QA H-01: cuando quedo pendiente la ponderacion de esta version anterior; nulo si no hay nada pendiente. */
    @Column(name = "points_sync_requested_at")
    private Instant pointsSyncRequestedAt;

    /**
     * HU71 (D15): la escala en la que el profesor carga los puntajes y lee las notas, 10 o 100.
     * Es solo de presentacion: puntajes y nota se guardan siempre sobre 100,00.
     */
    @Column(name = "grade_scale", nullable = false)
    private Integer gradeScale = DEFAULT_GRADE_SCALE;

    /** CI-73: como se corrige este contenido. Calculado, nunca elegido por el cliente. */
    @Enumerated(EnumType.STRING)
    @Column(name = "correction", nullable = false, length = CORRECTION_LENGTH)
    private CorrectionMode correction;

    /** HU78: si es un cuestionario comun o del mago. Lo elige el profesor al componer y no cambia. */
    @Enumerated(EnumType.STRING)
    @Column(name = "quiz_mode", nullable = false, length = QUIZ_MODE_LENGTH)
    private QuizMode quizMode = QuizMode.STANDARD;

    /** HU74: como lo ve el alumno, elegido por el profesor. No cambia la nota. */
    @Enumerated(EnumType.STRING)
    @Column(name = "presentation_mode", nullable = false, length = PRESENTATION_LENGTH)
    private PresentationMode presentationMode = PresentationMode.CLASSIC;

    /** HU74: si el alumno puede volver sobre sus respuestas (FREE) o solo avanzar (FORWARD_ONLY). */
    @Enumerated(EnumType.STRING)
    @Column(name = "navigation", nullable = false, length = NAVIGATION_LENGTH)
    private NavigationMode navigation = NavigationMode.FREE;

    /** HU74: la forma del nivel del arcade, elegida por el profesor (WALKWAY o TOWER). Solo se guarda. */
    @Enumerated(EnumType.STRING)
    @Column(name = "level_kind", nullable = false, length = LEVEL_KIND_LENGTH)
    private LevelKind levelKind = LevelKind.WALKWAY;

    /**
     * HU100: si cada intento sortea su propio orden de preguntas. Apagado, el alumno ve el orden
     * con el que el profesor compuso el contenido.
     */
    @Column(name = "shuffle_questions", nullable = false)
    private boolean shuffleQuestions;

    /**
     * Si el alumno ve la correccion de cada pregunta al terminar el intento. Apagado, solo ve su nota.
     * Por defecto true, como los contenidos anteriores a la opcion.
     */
    @Column(name = "show_correction", nullable = false)
    private boolean showCorrection = true;

    /** Cuando se compuso, en UTC. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * HU51 (CI-54): la cohorte de Cursos (Tema 02) del contenido, validada al componer.
     *
     * <p>Es el vinculo que permite rechazar la edicion de una pregunta de un curso archivado. No se
     * cambia despues de componer; {@code null} es un contenido sin curso identificado (anterior a
     * HU51, compuesto sin contexto de curso o copiado del marketplace).</p>
     */
    @Column(name = "course_cohort_id", updatable = false)
    private UUID courseCohortId;

    /**
     * Bolsa de preguntas: las reglas de sorteo; vacia en un contenido sin bolsa. Va antes de
     * {@link #items} a proposito: la cascada guarda primero las reglas, a las que apuntan las preguntas.
     */
    @OneToMany(mappedBy = "content", cascade = CascadeType.ALL, fetch = FetchType.LAZY, orphanRemoval = true)
    @OrderBy("ruleNumber ASC")
    private List<ContentDrawRuleEntity> drawRules = new ArrayList<>();

    /** Las preguntas del contenido, siempre en el orden con el que se compuso. */
    @OneToMany(mappedBy = "content", cascade = CascadeType.ALL, fetch = FetchType.LAZY, orphanRemoval = true)
    @OrderBy("order ASC")
    private List<ContentItemEntity> items = new ArrayList<>();

    /**
     * Crea un contenido vacio al que despues se le agregan sus preguntas.
     *
     * @param owningOrganizationId HU112: the composer's organization, from the validated context
     * @param newId          el contenidoId que se va a devolver
     * @param composerId     el profesor que compone
     * @param composedAt     el instante de la composicion
     */
    public ContentEntity(final UUID owningOrganizationId, final UUID newId, final String composerId,
                         final Instant composedAt) {
        this.organizationId = owningOrganizationId;
        this.id = newId;
        this.authorId = composerId;
        this.createdAt = composedAt;
    }

    /**
     * F-01: fija a quien pertenece esta version del contenido.
     *
     * <p>Con cohorte, el dueno es la cohorte y el desafio servido queda en {@link #challengeId}. Sin cohorte,
     * el dueno es el profesor autor. En los dos casos se registra quien creo la version, y quien la edito por
     * ultima vez arranca siendo el mismo.</p>
     *
     * @param challengeCohortId la cohorte validada del desafio, o {@code null} si el desafio no tiene cohorte
     * @param teacherId         el profesor que compone o copia, como lo identifica el gateway
     */
    public void assignOwnership(final UUID challengeCohortId, final String teacherId) {
        if (challengeCohortId == null) {
            this.ownerType = ContentOwnerType.TEACHER;
            this.ownerId = asUuid(teacherId);
        } else {
            this.ownerType = ContentOwnerType.COHORT;
            this.ownerId = challengeCohortId;
        }
        this.createdBy = asUuid(teacherId);
        this.lastEditedBy = this.createdBy;
    }

    /**
     * F-01: registra quien hizo la ultima edicion sobre esta version.
     *
     * @param teacherId el profesor que edita, como lo identifica el gateway
     */
    public void markEditedBy(final String teacherId) {
        this.lastEditedBy = asUuid(teacherId);
    }

    /**
     * F-01: guarda de que desafio y de que revision salio una copia, y quien era su autor original.
     *
     * @param source   el contenido copiado
     * @param revision la revision que se verifico al copiar
     */
    public void recordProvenance(final ContentEntity source, final String revision) {
        this.sourceChallengeId = source.getChallengeId();
        this.sourceVersion = revision;
        this.sourceAuthorId = asUuid(source.getAuthorId());
    }

    /**
     * F-01: la cohorte que gobierna el acceso a este contenido.
     *
     * <p>Prefiere la propiedad nueva y cae a {@link #courseCohortId} en las filas anteriores a F-01, que se
     * backfillearon como {@code TEACHER} pero ya tenian cohorte. {@code null} es un contenido sin cohorte: su
     * acceso sigue siendo del autor.</p>
     *
     * @return la cohorte del contenido, o {@code null} si se compuso sin curso
     */
    public UUID cohortIdForAccess() {
        if (ownerType == ContentOwnerType.COHORT && ownerId != null) {
            return ownerId;
        }
        return courseCohortId;
    }

    /**
     * Agrega una pregunta al contenido, en la posicion y con el puntaje pedidos.
     *
     * @param version    la version de la pregunta del banco
     * @param itemOrder  la posicion dentro del contenido, desde 1
     * @param itemPoints cuanto vale la pregunta
     * @return la fila creada, ya asociada al contenido
     */
    public ContentItemEntity addItem(final ItemVersionEntity version, final Integer itemOrder,
                                     final BigDecimal itemPoints) {
        final ContentItemEntity item = new ContentItemEntity(this, version, itemOrder, itemPoints);
        this.items.add(item);
        return item;
    }

    /**
     * Bolsa de preguntas: agrega una regla de sorteo.
     *
     * @param ruleNumber el numero de la regla dentro del contenido, desde 1
     * @param drawCount  cuantas preguntas de la regla recibe cada intento
     * @return la regla creada, ya asociada al contenido
     */
    public ContentDrawRuleEntity addDrawRule(final Integer ruleNumber, final Integer drawCount) {
        return addDrawRule(ruleNumber, drawCount, DistributionMode.RANDOM);
    }

    /**
     * Bolsa de preguntas: agrega una regla de sorteo con su forma de reparto.
     *
     * @param ruleNumber el numero de la regla dentro del contenido, desde 1
     * @param drawCount  cuantas preguntas de la regla recibe cada intento
     * @param mode       reparto equitativo: al azar o las menos recibidas; {@code null} es al azar
     * @return la regla creada, ya asociada al contenido
     */
    public ContentDrawRuleEntity addDrawRule(final Integer ruleNumber, final Integer drawCount,
                                             final DistributionMode mode) {
        final ContentDrawRuleEntity rule = new ContentDrawRuleEntity(this, ruleNumber, drawCount, mode);
        this.drawRules.add(rule);
        return rule;
    }

    /**
     * Bolsa de preguntas: si cada intento sortea parte de las preguntas.
     *
     * @return {@code true} si el contenido tiene alguna regla de sorteo
     */
    public boolean hasDrawRules() {
        return drawRules.stream().anyMatch(rule -> !rule.isDeleted());
    }

    /**
     * Reparto equitativo: si alguna regla viva reparte de forma equitativa. Es la unica condicion que hace
     * contar lo recibido y bloquear al abrir un intento; por defecto las reglas son al azar.
     *
     * @return {@code true} si hay una regla {@code BALANCED} sin dar de baja
     */
    public boolean hasBalancedRules() {
        return drawRules.stream().anyMatch(rule -> !rule.isDeleted() && rule.isBalanced());
    }

    /**
     * El id de quien compone llega del gateway como texto; las filas historicas pueden no ser UUID.
     *
     * @param value el id como lo manda el gateway
     * @return el UUID, o {@code null} si el valor no es uno
     */
    private static UUID asUuid(final String value) {
        try {
            return value == null ? null : UUID.fromString(value);
        } catch (IllegalArgumentException notUuid) {
            return null;
        }
    }
}
