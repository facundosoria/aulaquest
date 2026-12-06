# language: es
Característica: Resumen de cohorte por período
  #355: el Backoffice elige un período en el resumen de la cohorte. Con from y to,
  la XP y los completados por nodo cuentan sólo lo ocurrido en el rango; sin ellos,
  el resumen sigue siendo el acumulado.

  Antecedentes:
    Dado la cohorte del resumen con 5 alumnos que acumulan 1000 XP cada uno
    Y cada alumno del resumen ganó 100 XP el "2026-10-05"
    Y cada alumno del resumen ganó 50 XP el "2026-09-10"

  Escenario: Sin período el resumen es el acumulado
    Cuando el administrador pide el resumen de la cohorte
    Entonces el resumen informa 5000 XP en total
    Y el resumen no informa período

  Escenario: Con período cuenta sólo la XP ganada en el rango
    Cuando el administrador pide el resumen de la cohorte del "2026-10-01" al "2026-10-31"
    Entonces el resumen informa 500 XP en total
    Y el promedio de XP del resumen es 100
    Y el resumen informa el período del "2026-10-01" al "2026-10-31"

  Escenario: Una rectificación dentro del período resta XP
    Dado el primer alumno del resumen perdió 30 XP por una rectificación el "2026-10-20"
    Cuando el administrador pide el resumen de la cohorte del "2026-10-01" al "2026-10-31"
    Entonces el resumen informa 470 XP en total

  Escenario: El último día del rango está incluido
    Cuando el administrador pide el resumen de la cohorte del "2026-09-01" al "2026-09-10"
    Entonces el resumen informa 250 XP en total

  Escenario: Un rango invertido se rechaza
    Cuando el administrador pide el resumen de la cohorte del "2026-10-31" al "2026-10-01"
    Entonces el resumen se rechaza por rango inválido

  Escenario: Un rango de más de 53 semanas se rechaza
    Cuando el administrador pide el resumen de la cohorte del "2025-01-01" al "2026-10-31"
    Entonces el resumen se rechaza por rango inválido
