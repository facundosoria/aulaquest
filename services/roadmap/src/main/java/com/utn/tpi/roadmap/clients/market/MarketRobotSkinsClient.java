package com.utn.tpi.roadmap.clients.market;

import com.utn.tpi.roadmap.models.RobotSkin;

import java.util.Set;
import java.util.UUID;

/**
 * Skins de robot que un alumno posee, según Market. Roadmap solo lee: la posesión
 * es una orden confirmada en cualquier curso de la organización.
 */
@SuppressWarnings("PMD.CommentSize")
public interface MarketRobotSkinsClient {

    /**
     * Skins de pago que posee el alumno en la organización del contexto actual.
     * @param studentId alumno consultado
     * @return skins poseídas; nunca incluye la azul
     * @throws MarketRobotSkinsUnavailableException si Market no responde o no cumple el contrato
     */
    Set<RobotSkin> ownedBy(UUID studentId);
}
