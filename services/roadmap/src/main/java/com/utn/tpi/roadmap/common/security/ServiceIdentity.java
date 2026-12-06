package com.utn.tpi.roadmap.common.security;

/**
 * Identidad de servicio propagada por el Gateway.
 * Los scopes se conservan sin interpretarlos hasta acordar su formato.
 * @param serviceId identificador del servicio
 * @param scopes valor original de X-Service-Scopes
 */
public record ServiceIdentity(String serviceId, String scopes) {
}
