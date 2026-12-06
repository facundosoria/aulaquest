package ar.edu.utn.frc.tup.p4.models;

/** HU54 T10 / HU116: limites del motivo compartidos por el borde HTTP y el dominio. */
public final class CorrectionReasonLimits {

    /** Contrato G04-Motor v0.5: maximo de puntos de codigo Unicode, sin normalizar ni truncar. */
    public static final int MANUAL_MAX_CODE_POINTS = 2000;

    /** HU116: se conserva el limite previo de integridad, medido en unidades UTF-16. */
    public static final int INTEGRITY_MAX_LENGTH = 500;

    private CorrectionReasonLimits() {
    }
}
