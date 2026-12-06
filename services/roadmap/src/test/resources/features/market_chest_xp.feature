# language: es
Característica: XP de los premios de cofre de Mercado
  Como servicio de Roadmap
  Quiero asentar el XP que Mercado acredita cuando un alumno compra un cofre
  Para que sume al nivel, al ranking y a las insignias de umbral sin contar como avance académico

  # Issue #476 y DEC-033: Mercado publica CHEST_XP_CREDIT en market.events después de cobrar
  # el cofre. No hay evento de respuesta: lo que Roadmap no puede asentar va a market.events.DLT.
  Antecedentes:
    Dado un curso con la sección 1 y una sección 2 que exige la sección 1 y 600 XP como mínimo
    Y un alumno matriculado en el curso con 480 XP

  Escenario: Un premio válido suma al XP del alumno y queda como MARKET_CHEST
    Cuando Mercado acredita 150 XP de cofre por la orden "c73e1c66-419b-4b21-b0db-6e65b7f1165d"
    Entonces el saldo de XP del alumno en el curso es 630
    Y el ledger tiene 1 movimiento de cofre por la orden "c73e1c66-419b-4b21-b0db-6e65b7f1165d"
    Y el historial de XP muestra el movimiento como "MARKET_CHEST" con la orden "c73e1c66-419b-4b21-b0db-6e65b7f1165d"

  Escenario: Reprocesar el mismo evento no suma dos veces
    Cuando Mercado acredita 150 XP de cofre por la orden "orden-reenviada"
    Y Kafka vuelve a entregar el mismo evento
    Entonces el saldo de XP del alumno en el curso es 630
    Y el ledger tiene 1 movimiento de cofre por la orden "orden-reenviada"

  Escenario: La misma orden con otro event_id no suma dos veces
    Cuando Mercado acredita 150 XP de cofre por la orden "orden-repetida"
    Y Mercado acredita 150 XP de cofre por la orden "orden-repetida"
    Entonces el saldo de XP del alumno en el curso es 630
    Y el ledger tiene 1 movimiento de cofre por la orden "orden-repetida"

  Escenario: Dos órdenes distintas suman las dos
    Cuando Mercado acredita 150 XP de cofre por la orden "orden-1"
    Y Mercado acredita 70 XP de cofre por la orden "orden-2"
    Entonces el saldo de XP del alumno en el curso es 700

  Escenario: El premio otorga la insignia de XP mínimo que deja cumplida
    Dado el curso tiene una insignia de 600 XP como mínimo
    Cuando Mercado acredita 150 XP de cofre por la orden "orden-insignia"
    Entonces el alumno tiene la insignia de XP mínimo

  Escenario: Un premio que no llega al umbral no otorga la insignia
    Dado el curso tiene una insignia de 1000 XP como mínimo
    Cuando Mercado acredita 150 XP de cofre por la orden "orden-corta"
    Entonces el alumno no tiene la insignia de XP mínimo

  Escenario: El premio no otorga insignias de nodo aunque el alumno las cumpla
    Dado el curso tiene una insignia por completar un nodo obligatorio
    Y el alumno ya superó la sección 1
    Cuando Mercado acredita 150 XP de cofre por la orden "orden-nodo"
    Entonces el alumno no tiene la insignia del nodo obligatorio

  Escenario: El XP de cofre no abre una sección que pide XP mínimo
    Dado el alumno ya superó la sección 1
    Cuando Mercado acredita 150 XP de cofre por la orden "orden-desbloqueo"
    Entonces el saldo de XP del alumno en el curso es 630
    Y la sección 2 sigue bloqueada para el alumno

  Escenario: El XP de desafíos sí abre la sección aunque el alumno tenga XP de cofre
    Dado el alumno ya superó la sección 1
    Y Mercado acredita 150 XP de cofre por la orden "orden-mixta"
    Cuando el alumno suma 120 XP en desafíos
    Entonces la sección 2 queda habilitada para el alumno

  Escenario: Comprar un cofre no cuenta como actividad pero sí entra al XP diario
    Cuando Mercado acredita 150 XP de cofre por la orden "orden-actividad"
    Entonces el alumno no figura como activo en la cohorte
    Y el XP diario del alumno de hoy es 150

  Escenario: Un alumno sin matrícula en la cohorte va a la DLT
    Cuando Mercado acredita 150 XP de cofre a un alumno que no está matriculado
    Entonces el evento de Mercado se rechaza para la DLT
    Y el ledger no tiene movimientos de cofre

  Esquema del escenario: Un XP fuera de rango va a la DLT
    Cuando Mercado acredita <xp> XP de cofre por la orden "orden-invalida"
    Entonces el evento de Mercado se rechaza para la DLT
    Y el saldo de XP del alumno en el curso es 480

    Ejemplos:
      | xp      |
      | 0       |
      | -10     |
      | 1000001 |

  Escenario: Un pedido de XP de cofre que no publica Mercado se ignora
    Cuando el servicio "accounting-service" publica un CHEST_XP_CREDIT de 150 XP por la orden "orden-ajena"
    Entonces el saldo de XP del alumno en el curso es 480
    Y el ledger no tiene movimientos de cofre

  Escenario: Otros eventos de Mercado se ignoran
    Cuando Mercado publica un evento "PURCHASE_CONFIRMED"
    Entonces el saldo de XP del alumno en el curso es 480
    Y el ledger no tiene movimientos de cofre
