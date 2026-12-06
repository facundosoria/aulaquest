package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** HU113: umbrales configurables de las reglas que calculan alertas de integridad.
 * @param pasteMinChars mínimo de caracteres pegados
 * @param burstMinChars mínimo de caracteres insertados en ráfaga
 * @param burstMaxKeystrokeRatio máximo estricto entre teclas e inserciones
 * @param leftMinSeconds duración mínima fuera del examen para LEFT_EXAM
 * @param afterLeavingMinSeconds duración mínima fuera del examen para ANSWER_AFTER_LEAVING
 * @param afterLeavingWindow ventana posterior al regreso
 * @param typingMaxCharsPerSecond máximo estricto de caracteres por segundo
 */
@ConfigurationProperties(prefix = "app.integrity.thresholds")
public record IntegrityThresholds(int pasteMinChars, int burstMinChars, double burstMaxKeystrokeRatio,
                                  int leftMinSeconds, int afterLeavingMinSeconds, int afterLeavingWindow,
                                  double typingMaxCharsPerSecond) {

    /**
     * Verifica que los umbrales permitan evaluar eventos coherentes.
     * @param pasteMinChars mínimo de caracteres para pegado externo
     * @param burstMinChars mínimo de caracteres para una ráfaga
     * @param burstMaxKeystrokeRatio máximo estricto de proporción por teclas
     * @param leftMinSeconds duración mínima fuera del examen para LEFT_EXAM
     * @param afterLeavingMinSeconds duración mínima fuera del examen para ANSWER_AFTER_LEAVING
     * @param afterLeavingWindow segundos para atribuir una respuesta al regreso
     * @param typingMaxCharsPerSecond máximo estricto de velocidad de tipeo
     */
    public IntegrityThresholds {
        if (pasteMinChars < 0 || burstMinChars < 1 || burstMaxKeystrokeRatio < 0
                || leftMinSeconds < 1 || afterLeavingMinSeconds < 0 || afterLeavingWindow < 0 || typingMaxCharsPerSecond <= 0) {
            throw new IllegalArgumentException("los umbrales de integridad deben ser positivos");
        }
    }
}
