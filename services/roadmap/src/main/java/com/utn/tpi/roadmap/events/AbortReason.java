package com.utn.tpi.roadmap.events;

/**
 * Motivo de {@code CHALLENGE_ABORTED} según el Motor de Desafíos (Grupo 9, v2).
 * Sin efecto en el ledger: solo se valida y se registra (B-017 sigue propuesta).
 */
public enum AbortReason {

    /** El intento venció sin corrección (el Motor lo cierra como FAILED). */
    EXPIRED,

    /** El intento fue anulado por el profesor. */
    CANCELLED,

    /** El intento fue abandonado. */
    ABANDONED
}
