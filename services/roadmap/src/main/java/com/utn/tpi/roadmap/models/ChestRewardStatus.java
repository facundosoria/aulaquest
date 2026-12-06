package com.utn.tpi.roadmap.models;

/** Estado del premio de un intento del cofre, para no anunciar monedas que Accounting no confirmó. */
@SuppressWarnings("PMD.CommentSize")
public enum ChestRewardStatus {

    /** El intento no ganó premio, o todavía no terminó. */
    NONE,

    /** Ganó, pero Accounting todavía no confirmó el crédito. */
    PENDING,

    /** Accounting confirmó el crédito. */
    CONFIRMED,

    /** Accounting rechazó el crédito de forma definitiva. */
    FAILED
}
