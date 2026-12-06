package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.AttemptResultStatus;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.services.StudentCorrectionReleasePort.CorrectionRelease;
import ar.edu.utn.frc.tup.p4.services.StudentCorrectionReleasePort.Decision;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * HU74 - La regla unica que decide si el alumno ve la correccion de un intento: la clave, el resultado y el puntaje
 * de cada pregunta, y la devolucion.
 *
 * <p>La liberacion la elige el profesor en el desafio del Motor ({@code correction_release}: {@code ON_PASS},
 * {@code AFTER_NODE_CLOSE} o {@code NEVER}) y el Motor decide si la de ese intento ya es visible. Aca se exige ademas
 * que la evaluacion local este corregida por completo ({@code GRADED}). El interruptor viejo {@code show_correction}
 * del contenido ya no participa.</p>
 *
 * <p>Si el Motor no responde algo usable, la correccion queda oculta y tampoco se muestran las respuestas del alumno:
 * sin saber la liberacion no se puede descartar {@code NEVER}. {@code NEVER} se respeta aca aunque el Motor diga
 * visible. La decision no se guarda: cada lectura vuelve a preguntar, asi un cambio del profesor, una fecha de cierre
 * movida o una rectificacion se respetan. Para los puntajes de {@code result} y {@code submit}, sin nota final no se
 * le pregunta al Motor ({@link #correctionVisibleForContent}). El desafio y la organizacion
 * salen del contenido persistido, nunca del pedido. Quien llama ya verifico que el intento es del alumno, y llama
 * fuera de toda transaccion, para no retener una conexion de la base mientras espera al Motor.</p>
 *
 * <p>El cuestionario del mago informa si cada confirmacion fue correcta en el momento: es una excepcion documentada
 * en {@code hu74-revision-del-intento.md}, fuera de esta regla.</p>
 */
@Component
@RequiredArgsConstructor
public class StudentCorrectionPolicy {

    /** La liberacion que decide el Motor. */
    private final StudentCorrectionReleasePort releases;

    /** El contenido persistido del intento, de donde salen el desafio y la organizacion. */
    private final ContentRepository contents;

    /** La lectura corta del contenido, antes de la consulta al Motor. */
    private final ReadOnlyTransactions reads;

    /**
     * Lo que ve el alumno de la correccion de un intento.
     *
     * @param release           la liberacion del desafio, o null si el Motor no respondio algo usable
     * @param correctionVisible si se muestra la correccion
     */
    public record StudentCorrection(CorrectionRelease release, boolean correctionVisible) {

        /** Lo que ve el profesor: la correccion siempre, sin preguntarle al Motor. */
        public static final StudentCorrection TEACHER = new StudentCorrection(null, true);

        /**
         * Si se muestran las respuestas del alumno: solo con una liberacion conocida que no sea {@code NEVER}. Si el
         * Motor no respondio, no se sabe si el profesor eligio solo la nota, asi que tampoco se muestran.
         *
         * @return true con la correccion visible, o con {@code ON_PASS} o {@code AFTER_NODE_CLOSE}
         */
        public boolean submittedAnswersVisible() {
            return correctionVisible || release != null && release != CorrectionRelease.NEVER;
        }
    }

    /**
     * Lo que ve el alumno de la correccion de su intento, con el desafio y la organizacion ya leidos del contenido.
     *
     * @param status         el estado del intento, como en {@code result}
     * @param organizationId la organizacion del contenido, o null
     * @param challengeId    el desafio del Motor del contenido, o null
     * @param attemptId      el intento
     * @return la liberacion del Motor y si se muestra la correccion
     */
    public StudentCorrection decide(final AttemptResultStatus status, final UUID organizationId,
                                    final UUID challengeId, final UUID attemptId) {
        if (organizationId == null || challengeId == null) {
            return new StudentCorrection(null, false);
        }
        // Tambien sin nota final se pregunta: la liberacion decide si el alumno ve sus respuestas.
        final Decision decision = releases.decision(organizationId, challengeId, attemptId);
        return new StudentCorrection(decision.release(), status == AttemptResultStatus.GRADED
                && decision.release() != CorrectionRelease.NEVER && decision.correctionVisible());
    }

    /**
     * Si el alumno puede ver la correccion de su intento, leyendo el contenido por su id. Sin nota final no hace
     * falta preguntarle al Motor.
     *
     * @param status    el estado del intento, como en {@code result}
     * @param contentId el contenido del intento
     * @param attemptId el intento
     * @return true solo con el intento corregido y la correccion visible segun el Motor
     */
    public boolean correctionVisibleForContent(final AttemptResultStatus status, final UUID contentId,
                                               final UUID attemptId) {
        if (status != AttemptResultStatus.GRADED || contentId == null) {
            return false;
        }
        final ContentOwner owner = reads.execute(tx -> contents.findById(contentId)
                .map(content -> new ContentOwner(content.getOrganizationId(), content.getChallengeId()))
                .orElse(null));
        return owner != null
                && decide(status, owner.organizationId(), owner.challengeId(), attemptId).correctionVisible();
    }

    /**
     * De quien es un contenido, leido antes de soltar la conexion.
     *
     * @param organizationId la organizacion
     * @param challengeId    el desafio del Motor
     */
    private record ContentOwner(UUID organizationId, UUID challengeId) {
    }
}
