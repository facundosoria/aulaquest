# language: es
Característica: Sección 4 del ejemplo de los profes con XP mínimo
  Como equipo de desarrollo
  Quiero que la sección 4 exija la sección 2 y un mínimo de XP
  Para que el gate y el avance la desbloqueen recién cuando el alumno llega al XP

  # HT-20 escenario 2 y HU-58: la sección 4 exige la 2 y 500 XP. El XP mínimo se guarda por el
  # PATCH de reglas de la unidad y lo evalúan juntos el gate del Motor y el avance del alumno.
  Antecedentes:
    Dado un roadmap de los profes con las secciones 1 a 4, cada una con un desafío obligatorio
    Y la sección 4 exige la sección 2 y 500 XP como mínimo
    Y un alumno inscripto en el roadmap de los profes

  Escenario: Con la sección 2 completa pero sin llegar a 500 XP la 4 sigue bloqueada
    Cuando el alumno completa la sección 2
    Entonces la sección 4 sigue bloqueada
    Y el gate y el avance coinciden en todas las secciones

  Escenario: Al llegar a 500 XP la sección 4 se desbloquea
    Cuando el alumno completa la sección 2
    Y el alumno llega a 500 XP
    Entonces la sección 4 queda habilitada
    Y el gate y el avance coinciden en todas las secciones

  Escenario: Llegar a 500 XP sin completar la sección 2 no alcanza
    Cuando el alumno llega a 500 XP
    Entonces la sección 4 sigue bloqueada por "unit_prerequisite_pending"

  Esquema del escenario: El borde del mínimo: la sección 4 se abre con 500 XP o más
    Cuando el alumno completa la sección 2
    Y el alumno llega a <xp> XP
    Entonces la sección 4 <resultado>

    Ejemplos:
      | xp  | resultado                                        |
      | 0   | sigue bloqueada por "unit_prerequisite_pending"  |
      | 300 | sigue bloqueada por "unit_prerequisite_pending"  |
      | 499 | sigue bloqueada por "unit_prerequisite_pending"  |
      | 500 | queda habilitada                                 |
      | 501 | queda habilitada                                 |
