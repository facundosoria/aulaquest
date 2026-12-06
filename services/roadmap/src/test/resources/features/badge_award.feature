# language: es
Característica: Otorgamiento automático de insignias
  HU-21: al procesar el cierre de un desafío del Motor, Roadmap otorga las
  insignias que el alumno cumple, una sola vez, y avisa con BADGE_AWARDED.

  Escenario: Llegar al XP mínimo otorga la insignia
    Dado una insignia de XP mínimo 500 en el curso
    Y un alumno del curso con 480 XP
    Cuando el motor informa que superó un desafío de 30 XP
    Entonces el alumno recibe la insignia
    Y se avisa BADGE_AWARDED una sola vez

  Escenario: Reenviar el mismo cierre no otorga la insignia otra vez
    Dado una insignia de XP mínimo 500 en el curso
    Y un alumno del curso con 480 XP
    Cuando el motor informa 2 veces el mismo cierre de un desafío de 30 XP
    Entonces el alumno tiene la insignia una sola vez
    Y se avisa BADGE_AWARDED una sola vez

  Escenario: Completar una sección entera en un día otorga "sección en un día"
    Dado una insignia de sección en un día en el curso
    Y un alumno del curso con 0 XP
    Y el alumno ya superó hoy el primer desafío de la sección
    Cuando el motor informa que superó el último desafío de la sección
    Entonces el alumno recibe la insignia
    Y se avisa BADGE_AWARDED una sola vez
