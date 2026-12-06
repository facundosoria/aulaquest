# language: es
Característica: Gate y avance con una regla de nodo combinada
  Como equipo de desarrollo
  Quiero que la regla A y (B o C) de un nodo se evalúe igual en el gate y en el avance
  Para que el Motor y el alumno vean el mismo motivo de bloqueo

  Esquema del escenario: El Motor y el recorrido responden igual ante A y (B o C)
    Dado una unidad con los nodos A, B, C y X, donde X exige A y (B o C)
    Y un alumno inscripto en el roadmap de los profes
    Cuando el alumno supera los nodos "<superados>"
    Entonces el gate del Motor y el avance del alumno informan "<resultado>" para X

    Ejemplos:
      | superados | resultado            |
      | ninguno   | prerequisite_pending |
      | A         | prerequisite_pending |
      | B y C     | prerequisite_pending |
      | A y B     | habilitado           |
      | A y C     | habilitado           |
      | A, B y C  | habilitado           |
