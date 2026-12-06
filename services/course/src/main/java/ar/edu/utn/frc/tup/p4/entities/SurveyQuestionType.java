package ar.edu.utn.frc.tup.p4.entities;

/**
 * Question scale and input types available in an academic evaluation survey.
 */
@SuppressWarnings("PMD.CommentSize")
public enum SurveyQuestionType {

    /** Standard UTN scale: Excelente (E), Muy Bueno (MB), Bueno (B), Regular (R), Malo (M), No Contesta (N/C). */
    SCALE_UTN_STANDARD,

    /** Net Promoter Score scale: 1 to 10. */
    SCALE_NPS_1_10,

    /** Importance scale: Muy Importante, Importante, Poco Importante, Sin Importancia, No deseo contestar. */
    SCALE_IMPORTANCE,

    /** Frequency scale: Siempre, Muchas veces, A veces, Casi nunca, Nunca, No deseo contestar. */
    SCALE_FREQUENCY,

    /** Open-ended text question. */
    TEXT
}
