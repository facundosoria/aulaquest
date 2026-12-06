# language: es
Característica: Minijuego del cofre
  El alumno elige dos cartas entre 28 y gana 2 monedas si forman pareja. El servidor reparte
  y decide la victoria, y Accounting acredita el premio una sola vez (tpi-accounting#417).

  Antecedentes:
    Dado que el profesor prendió el cofre del curso
    Y un alumno inscripto que abre el cofre

  Escenario: Encontrar una pareja acredita las monedas
    Cuando empieza la partida
    Y elige dos cartas que forman pareja
    Entonces gana la partida
    Y el premio queda confirmado por 2 monedas
    Y Accounting acreditó el intento una sola vez

  Escenario: Dos cartas distintas terminan el intento sin premio
    Cuando empieza la partida
    Y elige dos cartas que no forman pareja
    Entonces pierde la partida
    Y el intento no tiene premio
    Y Accounting no recibió ningún crédito

  Escenario: El reparto no se revela antes de elegir
    Cuando empieza la partida
    Entonces la respuesta no incluye ningún símbolo

  Escenario: Reintentar una elección no duplica el premio
    Cuando empieza la partida
    Y elige dos cartas que forman pareja
    Y reintenta la última elección
    Entonces gana la partida
    Y Accounting acreditó el intento una sola vez

  Escenario: Si Accounting no responde el premio no se pierde
    Dado que Accounting no responde
    Cuando empieza la partida
    Y elige dos cartas que forman pareja
    Entonces gana la partida
    Y el premio queda pendiente
    Cuando Accounting vuelve a responder y se reintenta la última elección
    Entonces el premio queda confirmado por 2 monedas

  Escenario: Un rechazo definitivo de Accounting se informa como fallido
    Dado que Accounting rechaza el crédito con "ACCOUNTING_ACCOUNT_INACTIVE"
    Cuando empieza la partida
    Y elige dos cartas que forman pareja
    Entonces gana la partida
    Y el premio queda fallido

  Escenario: Elegir antes de empezar se rechaza
    Cuando elige la carta 0 sin empezar la partida
    Entonces la partida responde 409 con el código "CHEST_ATTEMPT_NOT_STARTED"

  Escenario: Otro alumno no puede jugar el intento
    Cuando otro alumno intenta empezar la partida
    Entonces la partida responde 404 con el código "CHEST_ATTEMPT_NOT_FOUND"

  Escenario: Un intento dentro del cooldown es rechazado
    Cuando otro intento se abre inmediatamente por el mismo alumno
    Entonces la partida responde 409 con el código "CHEST_COOLDOWN_ACTIVE"

  Escenario: Un profesor de la cohorte puede configurar las monedas del cofre
    Dado que el profesor configura el cofre con 5 monedas
    Cuando empieza la partida
    Y elige dos cartas que forman pareja
    Entonces gana la partida
    Y el premio queda confirmado por 5 monedas
    Y Accounting acreditó el intento una sola vez

  Escenario: Un curso donde el profesor no prendió el cofre no deja abrirlo
    Cuando un alumno inscripto en un curso sin el cofre prendido intenta abrirlo
    Entonces la partida responde 409 con el código "CHEST_DISABLED"

  Escenario: Si el profesor apaga el cofre con la partida empezada, elegir se rechaza
    Cuando empieza la partida
    Y el profesor apaga el cofre
    Y elige la carta 0
    Entonces la partida responde 409 con el código "CHEST_DISABLED"
    Y Accounting no recibió ningún crédito

  Escenario: Si el alumno se da de baja con la partida empezada, elegir se rechaza
    Cuando empieza la partida
    Y el alumno se da de baja del curso
    Y elige la carta 0
    Entonces la partida responde 403 con el código "ROADMAP_STUDENT_NOT_ENROLLED"
    Y Accounting no recibió ningún crédito

  Escenario: Un profesor ajeno a la cohorte no puede configurar el cofre
    Cuando un profesor ajeno intenta configurar el cofre con 5 monedas
    Entonces la partida responde 403 con el código "ROADMAP_COURSE_NOT_OWNER"
