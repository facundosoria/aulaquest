package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.dtos.contents.DraftSavedResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.SaveDraftRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.StudentContentResponse;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.AttemptAccess;
import ar.edu.utn.frc.tup.p4.models.NavigationMode;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.security.OwnershipDeniedException;
import ar.edu.utn.frc.tup.p4.services.DraftReadPort;
import ar.edu.utn.frc.tup.p4.services.QuestionDrawService;
import ar.edu.utn.frc.tup.p4.services.WizardAttemptErrors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * HU47, HU65, CI-53, H-23: el borrador del intento propio, las versiones presentadas y el plazo.
 *
 * <p>Toda escritura bloquea la fila del intento ({@code draft_attempt}), la misma que bloquea el
 * cierre: un guardado y una entrega del mismo intento no se pisan, y los intentos de distintos
 * alumnos no se esperan entre si. El contenido compuesto es inmutable y se lee sin bloqueo. El
 * formato y los limites de las respuestas son de {@link DraftAnswers}.</p>
 */
@Service
public class DraftService implements DraftReadPort {

    /** CI-53: el contenido que se lee ya no tiene las versiones del intento. */
    private static final String COMPOSITION_CHANGED = "la composicion cambio durante la lectura";

    /** HU79: la version confirmada no es del intento o no se le presento al alumno. */
    private static final String UNKNOWN_VERSION = "item_version_id: version desconocida, ajena o no presentada";

    /** Persistencia compartida con el cierre (HU16, HU65, HU66). */
    private final DraftAttemptRepository drafts;

    /** Las versiones que compone cada contenido. */
    private final ContentRepository contents;

    /** Serializacion del conjunto de versiones presentadas. */
    private final JsonMapper mapper;

    /** H-23: reloj reemplazable en tests. */
    private final Clock clock;

    /** El formato y los limites de las respuestas. */
    private final DraftAnswers answers;

    /** Reglas compartidas de pertenencia, bloqueo y apertura de escrituras del intento. */
    private final AttemptWriteGuard writeGuard;

    /** HU100: la fuente de azar del orden de las preguntas. */
    private final RandomGenerator random;

    /** Bolsa de preguntas: las que recibio cada intento. */
    private final QuestionDrawService questionDraws;

    /**
     * Crea el servicio.
     *
     * @param draftRepository      los intentos y sus borradores
     * @param contentRepository    los contenidos compuestos
     * @param jsonMapper           el mapper de la aplicacion
     * @param appClock             el reloj UTC de la aplicacion
     * @param draftAnswers         el formato y los limites de las respuestas
     * @param attemptWriteGuard    reglas compartidas de escritura del intento
     * @param drawService          bolsa de preguntas: las que recibio cada intento
     */
    public DraftService(final DraftAttemptRepository draftRepository, final ContentRepository contentRepository,
                        final JsonMapper jsonMapper, final Clock appClock, final DraftAnswers draftAnswers,
                        final AttemptWriteGuard attemptWriteGuard, final QuestionDrawService drawService) {
        this.drafts = draftRepository;
        this.contents = contentRepository;
        this.mapper = jsonMapper;
        this.clock = appClock;
        this.answers = draftAnswers;
        this.writeGuard = attemptWriteGuard;
        this.random = new SecureRandom();
        this.questionDraws = drawService;
    }

    /**
     * {@inheritDoc}
     *
     * <p>Solo lee: la vista del alumno bloquea recien en {@link #present}.</p>
     */
    @Override
    @Transactional(readOnly = true)
    public AttemptAccess open(final String studentId, final UUID attemptId) {
        final DraftAttemptEntity draft = drafts.findByDeliveryId(attemptId)
                .orElseThrow(AttemptNotFoundException::new);
        if (!studentId.equals(draft.getStudentId())) {
            throw new OwnershipDeniedException(AttemptWriteGuard.NOT_OWNER);
        }
        return accessOf(draft, attemptId);
    }

    /**
     * El intento tal como lo ve el alumno: de quien es, sobre que contenido, hasta cuando y que pasa
     * al vencer (HU102).
     *
     * @param draft     el intento
     * @param attemptId el intento de la ruta
     * @return el intento resuelto
     */
    private static AttemptAccess accessOf(final DraftAttemptEntity draft, final UUID attemptId) {
        return new AttemptAccess(draft.getStudentId(), draft.getContentId(), attemptId, draft.getClosesAt(),
                draft.getOnTimeLimit());
    }

    /**
     * {@inheritDoc}
     *
     * <p>Bloquea la fila del intento, igual que el guardado y el cierre: una lectura concurrente
     * con una entrega ve el borrador de antes o el de despues, nunca uno a medias.</p>
     */
    @Override
    @Transactional
    public Optional<StudentContentResponse.Draft> present(final AttemptAccess attempt, final Set<Long> versions) {
        final DraftAttemptEntity draft = lockOwn(attempt.attemptId(), attempt.studentId());
        if (!composedVersions(draft).equals(versions)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, COMPOSITION_CHANGED);
        }
        if (draft.getPresentedVersions() == null) {
            // HU65: el motor abre el intento sin versiones; la primera lectura las fija.
            draft.present(mapper.writeValueAsString(new TreeSet<>(versions)));
            drafts.saveAndFlush(draft);
        } else if (!versions.equals(presented(draft))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "las versiones presentadas no pueden cambiar");
        }
        if (draft.getAnswers() == null) {
            return Optional.empty();
        }
        final List<StudentContentResponse.Answer> saved = answers.read(draft.getAnswers()).stream()
                .map(answer -> new StudentContentResponse.Answer(answer.itemVersionId(), answer.response()))
                .toList();
        return Optional.of(new StudentContentResponse.Draft(saved, draft.getUpdatedAt()));
    }

    /**
     * Reemplaza el borrador dentro de la misma transaccion que valida su estado. En un intento del
     * mago responde 409: ahi el borrador lo escribe solo la confirmacion (HU79 CA6).
     *
     * @param studentId el alumno que trae el gateway
     * @param attemptId el intento de la ruta
     * @param request   las respuestas parciales
     * @return el instante del guardado
     */
    @Transactional
    public DraftSavedResponse save(final String studentId, final UUID attemptId, final SaveDraftRequest request) {
        final DraftAttemptEntity draft = lockOwn(attemptId, studentId);
        // HU79 CA6: en el mago solo la confirmacion escribe el borrador, de a una respuesta.
        if (contents.findQuizModeById(draft.getContentId()).orElse(QuizMode.STANDARD) == QuizMode.WIZARD) {
            throw new TheoryException(TheoryErrorCode.THEORY_ATTEMPT_SEQUENTIAL_ONLY, WizardAttemptErrors.SEQUENTIAL_ONLY);
        }
        requireOpen(draft, attemptId);
        final List<DraftAnswers.StoredAnswer> current = answers.read(draft.getAnswers());
        final String replaced = answers.replaceAll(request, writableVersions(draft), current);
        // HU74: en un contenido de solo avanzar, una respuesta ya dada no cambia ni se borra.
        if (navigationOf(draft) == NavigationMode.FORWARD_ONLY) {
            ForwardOnlyDraft.requireKept(current, answers.read(replaced));
        }
        final Instant now = writeTime(draft, attemptId);
        draft.saveAnswers(replaced, now);
        drafts.saveAndFlush(draft);
        return new DraftSavedResponse(now);
    }

    /**
     * {@inheritDoc}
     *
     * <p>Mismo bloqueo, mismas validaciones y misma normalizacion que el guardado comun, pero
     * agrega una sola respuesta en lugar de reemplazar el borrador, y nunca cambia una ya guardada.</p>
     *
     * <p>Repetir la misma respuesta se resuelve antes de mirar si el intento sigue abierto: no
     * escribe nada, asi que un doble clic en la ultima pregunta, que la primera confirmacion ya
     * cerro (HU79), devuelve lo mismo en lugar de un 409.</p>
     */
    @Override
    @Transactional
    public JsonNode appendAnswer(final String studentId, final UUID attemptId, final Long itemVersionId,
                                 final JsonNode response) {
        final DraftAttemptEntity draft = lockOwn(attemptId, studentId);
        if (draft.getPresentedVersions() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, AttemptWriteGuard.READ_FIRST);
        }
        if (itemVersionId == null || !writableVersions(draft).contains(itemVersionId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, UNKNOWN_VERSION);
        }
        final List<DraftAnswers.StoredAnswer> stored = new ArrayList<>(answers.read(draft.getAnswers()));
        final Optional<DraftAnswers.StoredAnswer> previous = stored.stream()
                .filter(answer -> itemVersionId.equals(answer.itemVersionId()))
                .findFirst();
        // H-06: la ya guardada no se revalida, asi reconfirmar una respuesta anterior a la validacion de forma no da 400.
        final JsonNode normalized = answers.normalize(itemVersionId, response,
                previous.map(DraftAnswers.StoredAnswer::response).orElse(null));
        if (previous.isPresent()) {
            // HU79: confirmar otra vez lo mismo no cambia nada; otra respuesta, nunca.
            if (previous.get().response().equals(normalized)) {
                return normalized;
            }
            throw new TheoryException(TheoryErrorCode.THEORY_ATTEMPT_ANSWER_LOCKED, WizardAttemptErrors.ANSWER_LOCKED,
                    Map.of("itemVersionId", itemVersionId));
        }
        requireOpen(draft, attemptId);
        stored.add(new DraftAnswers.StoredAnswer(itemVersionId, normalized));
        draft.saveAnswers(answers.serialize(stored), writeTime(draft, attemptId));
        drafts.saveAndFlush(draft);
        return normalized;
    }

    /**
     * Un intento acepta respuestas si no esta cerrado y ya se leyeron sus preguntas (HU65).
     *
     * @param draft     el intento, ya bloqueado
     * @param attemptId el intento de la ruta
     * @throws ResponseStatusException 409 si esta cerrado o todavia no se leyeron sus preguntas
     */
    private void requireOpen(final DraftAttemptEntity draft, final UUID attemptId) {
        writeGuard.requireOpen(draft, attemptId);
    }

    /**
     * Las versiones que el alumno puede contestar: las compuestas que ademas se le presentaron.
     *
     * @param draft el intento
     * @return las versiones que se pueden contestar
     */
    private Set<Long> writableVersions(final DraftAttemptEntity draft) {
        final Set<Long> allowed = new HashSet<>(composedVersions(draft));
        allowed.retainAll(presented(draft));
        return allowed;
    }

    /**
     * El instante del guardado, si el plazo del intento todavia lo admite. Se toma despues de
     * esperar el bloqueo y validar: no se admite tolerancia (H-23).
     *
     * @param draft     el intento
     * @param attemptId el intento de la ruta
     * @return el instante del guardado
     * @throws TheoryException 409 {@code THEORY_ATTEMPT_DEADLINE_PASSED} si vencio el plazo (HU102)
     */
    private Instant writeTime(final DraftAttemptEntity draft, final UUID attemptId) {
        final Instant now = clock.instant();
        writeGuard.requireWritable(draft, attemptId, now);
        return now;
    }

    /**
     * {@inheritDoc}
     *
     * <p>Sortea con el mismo bloqueo de la fila del intento que {@link #present}: dos lecturas a la
     * vez del mismo intento no sortean dos ordenes, la segunda espera y lee el que guardo la
     * primera. El azar no sale del alumno ni del contenido, asi que cada reintento tiene su propio
     * orden. Sin la opcion no se bloquea ni se guarda nada: {@code shuffle_questions} no cambia
     * despues de componer, asi que nunca hay un orden sorteado que leer, y el del profesor ya esta
     * en el contenido.</p>
     */
    @Override
    @Transactional
    public List<Long> questionOrder(final AttemptAccess attempt, final List<Long> composed, final boolean shuffle) {
        if (!shuffle) {
            return composed;
        }
        final DraftAttemptEntity draft = lockOwn(attempt.attemptId(), attempt.studentId());
        if (draft.getQuestionOrder() != null) {
            final List<Long> saved = mapper.readValue(draft.getQuestionOrder(), new TypeReference<>() { });
            if (!new HashSet<>(saved).equals(new HashSet<>(composed))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, COMPOSITION_CHANGED);
            }
            return saved;
        }
        final List<Long> drawn = new ArrayList<>(composed);
        Collections.shuffle(drawn, random);
        draft.order(mapper.writeValueAsString(drawn));
        drafts.saveAndFlush(draft);
        return drawn;
    }

    /**
     * Bloquea la fila del intento y la relee de la base.
     *
     * <p>Si la transaccion ya habia leido el intento antes de bloquearlo (la confirmacion del mago lo
     * resuelve primero con {@link #open}), JPA devuelve la entidad que tenia en memoria aunque el
     * {@code SELECT ... FOR UPDATE} haya esperado a otra transaccion: sin releerla, un doble clic
     * decidiria con el borrador de antes de que la otra confirmacion lo guardara (HU79).</p>
     *
     * @param attemptId el intento
     * @param studentId el alumno que trae el gateway
     * @return el intento bloqueado, con lo ultimo que se guardo
     */
    private DraftAttemptEntity lockOwn(final UUID attemptId, final String studentId) {
        return writeGuard.lockOwn(attemptId, studentId);
    }

    private Set<Long> composedVersions(final DraftAttemptEntity draft) {
        // Bolsa de preguntas: el intento solo compone las que le tocaron.
        return questionDraws.drawnVersionIds(draft.getDeliveryId(), draft.getContentId())
                .<Set<Long>>map(Set::copyOf)
                .orElseGet(() -> contents.findComposedVersionIds(draft.getContentId()));
    }

    /**
     * HU74: la navegacion del contenido del intento, que se lee del mismo contenido que las versiones.
     *
     * @param draft el intento bloqueado
     * @return la navegacion, FREE si el contenido no aparece
     */
    private NavigationMode navigationOf(final DraftAttemptEntity draft) {
        return contents.findById(draft.getContentId()).map(ContentEntity::getNavigation).orElse(NavigationMode.FREE);
    }

    private Set<Long> presented(final DraftAttemptEntity draft) {
        return draft.getPresentedVersions() == null ? Set.of()
                : mapper.readValue(draft.getPresentedVersions(), new TypeReference<>() { });
    }
}
