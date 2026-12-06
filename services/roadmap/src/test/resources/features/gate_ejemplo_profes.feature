# language: es
Característica: Gate y avance con el ejemplo de los profes (secciones 1 a 5)
  Como equipo de desarrollo
  Quiero que el gate que consulta el Motor y el avance que ve el alumno bloqueen lo mismo
  Para que el alumno vea bloqueado exactamente lo que el gate bloquea

  # Dependencias del ejemplo (03-requerimientos-profes): la 3 exige la 1 y la 2; la 4 exige
  # la 2; la 5 exige todo lo anterior. «Completar una unidad» es superar sus nodos obligatorios.
  # El XP mínimo de la sección 4 está en gate_ejemplo_profes_xp_minimo.feature.
  Antecedentes:
    Dado un roadmap de los profes con las secciones 1 a 5, cada una con un desafío obligatorio
    Y la sección 3 exige las secciones 1 y 2
    Y la sección 4 exige la sección 2
    Y la sección 5 exige todas las anteriores
    Y un alumno inscripto en el roadmap de los profes

  Escenario: Completar las secciones 1 y 2 desbloquea la 3 y la 5 sigue bloqueada
    Cuando el alumno completa las secciones 1 y 2
    Entonces la sección 3 queda habilitada
    Y la sección 5 sigue bloqueada por "unit_prerequisite_pending"
    Y el gate y el avance coinciden en todas las secciones

  Escenario: Con una sola de las dos secciones requeridas la 3 sigue bloqueada
    Cuando el alumno completa la sección 1
    Entonces la sección 3 sigue bloqueada por "unit_prerequisite_pending"
    Y el gate y el avance coinciden en todas las secciones

  Escenario: La sección 5 exige todo lo anterior, incluida la 4
    Cuando el alumno completa las secciones 1, 2 y 3
    Entonces la sección 5 sigue bloqueada por "unit_prerequisite_pending"
    Cuando el alumno completa la sección 4
    Entonces la sección 5 queda habilitada
    Y el gate y el avance coinciden en todas las secciones

  Escenario: Una regla OR entre secciones se abre con una sola de las dos
    Dado la sección 6 exige la sección 1 o la sección 2
    Cuando el alumno completa la sección 2
    Entonces la sección 6 queda habilitada
    Y el gate y el avance coinciden en todas las secciones

  Escenario: Un requisito dado de baja deja de contar
    Dado la sección 2 se da de baja
    Cuando el alumno completa la sección 1
    Entonces la sección 3 queda habilitada
    Y el gate y el avance coinciden en todas las secciones
