package com.utn.tpi.roadmap.clients;

/**
 * Modo de un cliente saliente de {@code clients/}: contra el servicio
 * real por el Gateway o contra su doble en memoria (T-03.5, HT-03).
 * Se elige por property (no por perfil de Spring) para poder combinar
 * un cliente real con un doble en la misma corrida, que es el caso de
 * hoy: Courses tiene cliente real (T-03.4) e Inventario todavía no
 * (T-03.2).
 */
public enum ClientMode {

    /** Llama al servicio real por el Gateway (agent.md §4.1). */
    HTTP,

    /** Doble en memoria, determinista y sin red (T-03.5). */
    STUB
}
