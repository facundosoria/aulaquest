# language: es
Característica: Reversión de un intento liquidado
  Como servicio de Roadmap
  Quiero descontar la XP cuando Accounting responde a una reversión
  Para que el saldo, el nivel y el ranking reflejen solo intentos válidos

  Antecedentes:
    Dado un alumno con un intento aprobado de 250 XP

  Escenario: Accounting confirma la reversión y se descuenta la XP
    Cuando Accounting confirma la reversión del intento
    Entonces el saldo de XP del alumno es 0
    Y el intento tiene una fila REVERSED de -250 XP con revisión 2 y sin nota
    Y el nodo del intento sigue completado

  Escenario: Un intento sin nada para devolver también descuenta la XP
    Cuando Accounting rechaza la reversión con motivo "NOTHING_TO_REVERSE"
    Entonces el saldo de XP del alumno es 0
    Y el intento tiene 1 filas REVERSED

  Escenario: Un rechazo por reservas pendientes conserva la XP
    Cuando Accounting rechaza la reversión con motivo "REVERSAL_BLOCKED_BY_PENDING_HOLDS"
    Entonces el saldo de XP del alumno es 250
    Y el intento tiene 0 filas REVERSED

  Escenario: Pedir la reversión todavía no descuenta la XP
    Cuando el motor pide la reversión del intento
    Entonces el saldo de XP del alumno es 250
    Y el intento tiene 0 filas REVERSED

  Escenario: Dos respuestas del mismo intento descuentan una sola vez
    Cuando Accounting confirma la reversión del intento
    Y Accounting rechaza la reversión con motivo "NOTHING_TO_REVERSE"
    Entonces el saldo de XP del alumno es 0
    Y el intento tiene 1 filas REVERSED

  Escenario: Una rectificación posterior no vuelve a acreditar XP
    Dado Accounting confirmó la reversión del intento
    Cuando el motor rectifica el intento a 300 XP con revisión 2
    Entonces el saldo de XP del alumno es 0
    Y el intento tiene 2 filas en el ledger

  Escenario: Reintentar un nodo ya completado no paga XP
    Dado Accounting confirmó la reversión del intento
    Cuando el alumno aprueba otro intento del mismo nodo con 250 XP
    Entonces el saldo de XP del alumno es 0

  Escenario: La nota de un intento revertido sale del ranking
    Cuando Accounting confirma la reversión del intento
    Entonces el alumno no tiene notas para el desempate del ranking

  Escenario: La reversión de un intento desconocido va a la DLT
    Cuando Accounting confirma la reversión de un intento que Roadmap no registró
    Entonces el evento se rechaza para la DLT
    Y el saldo de XP del alumno es 250
