package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AiUsageProfileCalculator.Result;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiUsageProfileRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiUsageProfileRepository.AttemptFacts;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageFeedbackResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageProfileResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageProfileResponse.Feedback;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageProfileResponse.Pattern;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

/**
 * El perfil de uso de IA de un intento (contrato 3.1): indicadores, patrones y feedback calculados sin LLM a partir de
 * la evidencia. Es formativo: no cambia ninguna nota ni pasa por el Motor. Se calcula y se guarda al cerrar el
 * intento; si no hay fila guardada se calcula a pedido.
 */
@Slf4j
@Service
@SuppressWarnings("PMD.CommentSize")
public class AiUsageProfileService {

    /** Versión del cálculo que se guarda y se devuelve. */
    public static final String VERSION = "aiu-v1";

    /** Política de un intento sin IA. */
    private static final String NO_POLICY = "NONE";

    /** Lee la evidencia del intento. */
    private final ProfileEvidenceReader reader;

    /** Calcula los indicadores. */
    private final AiUsageProfileCalculator calculator;

    /** Reconoce los patrones. */
    private final AiUsagePatternRules patternRules;

    /** Arma el feedback. */
    private final AiUsageFeedbackRules feedbackRules;

    /** Guarda y lee el perfil. */
    private final AiUsageProfileRepository repository;

    /** Codec JSON del perfil guardado. */
    private final JsonMapper json;

    /** Transaccion propia del guardado al cerrar: se corre ya confirmado el cierre y no puede arrastrarlo. */
    private final TransactionTemplate ownTransaction;

    /** Reloj del cálculo. */
    private final Clock clock;

    /**
     * Crea el servicio.
     * @param evidenceReader lee la evidencia del intento
     * @param profileCalculator calcula los indicadores
     * @param rules recognizes patterns and builds feedback
     * @param profileRepository guarda y lee el perfil
     * @param jsonMapper el mapper JSON compartido
     * @param timeSource reloj del cálculo
     * @param transactionManager administrador de transacciones, para guardar en una transaccion propia
     */
    AiUsageProfileService(ProfileEvidenceReader evidenceReader, AiUsageProfileCalculator profileCalculator,
            ProfileRules rules, AiUsageProfileRepository profileRepository, JsonMapper jsonMapper, Clock timeSource,
            PlatformTransactionManager transactionManager) {
        this.reader = evidenceReader;
        this.calculator = profileCalculator;
        this.patternRules = rules.patterns();
        this.feedbackRules = rules.feedback();
        this.repository = profileRepository;
        this.json = jsonMapper;
        this.clock = timeSource;
        this.ownTransaction = new TransactionTemplate(transactionManager);
        this.ownTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Calcula el perfil de un intento con la evidencia de hoy, sin guardarlo.
     * @param attemptId el intento
     * @return el perfil
     * @throws AttemptNotFoundException si el intento no existe
     */
    public AiUsageProfileResponse compute(String attemptId) {
        return compute(attemptId, facts(attemptId));
    }

    private AiUsageProfileResponse compute(String attemptId, AttemptFacts facts) {
        ProfileEvidence evidence = reader.read(attemptId, facts);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        if (evidence.prompts().isEmpty() || NO_POLICY.equals(evidence.policy())) {
            return new AiUsageProfileResponse(attemptId, evidence.policy(), VERSION, now, false,
                    calculator.empty(evidence), List.of(), feedbackRules.noAiUsed());
        }
        Result result = calculator.calculate(evidence);
        List<Pattern> patterns = patternRules.recognize(result);
        List<Feedback> feedback = feedbackRules.build(result, patterns);
        return new AiUsageProfileResponse(attemptId, evidence.policy(), VERSION, now, true, result.indicators(),
                patterns, feedback);
    }

    /**
     * El perfil para el docente: el guardado al cerrar, o uno calculado en el momento que no se guarda.
     * @param attemptId el intento
     * @return el perfil
     */
    public AiUsageProfileResponse profile(String attemptId) {
        return stored(attemptId).orElseGet(() -> compute(attemptId));
    }

    /**
     * Calcula y guarda el perfil al cerrar el intento. Nunca lanza: si algo falla se registra y el perfil queda para
     * calcularse a pedido.
     * @param attemptId el intento que se cerró
     */
    public void recordAtClose(String attemptId) {
        try {
            ownTransaction.executeWithoutResult(status -> {
                AttemptFacts facts = facts(attemptId);
                store(attemptId, facts, compute(attemptId, facts));
            });
        } catch (RuntimeException failure) {
            log.warn("AI usage profile of attempt {} could not be stored: {}", attemptId,
                    failure.getClass().getSimpleName(), failure);
        }
    }

    /**
     * La versión formativa para el alumno: usa el perfil guardado y, si el intento cerró antes de esta versión, lo
     * calcula y lo guarda.
     * @param attemptId el intento ya cerrado
     * @return el feedback sin patrones, turnos ni umbrales
     */
    public AiUsageFeedbackResponse feedback(String attemptId) {
        AiUsageProfileResponse profile = stored(attemptId).orElseGet(() -> computeAndKeep(attemptId));
        return student(profile);
    }

    private AiUsageProfileResponse computeAndKeep(String attemptId) {
        AttemptFacts facts = facts(attemptId);
        AiUsageProfileResponse profile = compute(attemptId, facts);
        try {
            store(attemptId, facts, profile);
        } catch (RuntimeException failure) {
            log.warn("AI usage profile of attempt {} could not be stored: {}", attemptId,
                    failure.getClass().getSimpleName());
        }
        return profile;
    }

    private void store(String attemptId, AttemptFacts facts, AiUsageProfileResponse profile) {
        if (facts.organizationId() == null) {
            return;
        }
        repository.upsert(attemptId, facts.organizationId(), VERSION, json.writeValueAsString(profile),
                profile.computedAt());
    }

    private Optional<AiUsageProfileResponse> stored(String attemptId) {
        try {
            return repository.find(attemptId)
                    .map(row -> json.readValue(row.payload(), AiUsageProfileResponse.class));
        } catch (RuntimeException unreadable) {
            log.warn("Stored AI usage profile of attempt {} is unreadable: {}", attemptId,
                    unreadable.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private AttemptFacts facts(String attemptId) {
        return repository.attemptFacts(attemptId).orElseThrow(() -> new AttemptNotFoundException(attemptId));
    }

    // Deja afuera patrones, turnos, umbrales, similitud y desglose por línea.
    private static AiUsageFeedbackResponse student(AiUsageProfileResponse profile) {
        var indicators = profile.indicators();
        var origin = indicators.ownership().codeOrigin();
        long known = AiUsageProfileCalculator.totalLines(new ar.edu.utn.frc.tup.p4.assessment.evidence.domain
                .CodeOriginBreakdown(origin.humanLines(), origin.agentAppliedLines(),
                        origin.agentAppliedThenEditedLines(), origin.aiPastedLines(), origin.unknownLines()));
        AiUsageFeedbackResponse.Summary summary = new AiUsageFeedbackResponse.Summary(indicators.promptsTotal(),
                indicators.turnsTotal(), AiUsageProfileCalculator.ratio(origin.humanLines(), known),
                indicators.verification().aiChangesFollowedByOwnRunRatio(), indicators.intents());
        return new AiUsageFeedbackResponse(profile.attemptId(), profile.available(), profile.profileVersion(),
                summary, profile.feedback().stream()
                        .map(item -> new AiUsageFeedbackResponse.Item(item.code(), item.kind(), item.params()))
                        .toList());
    }
}
