# language: es
Característica: El avance le dice al alumno qué le falta para desbloquear un nodo
  Como alumno
  Quiero ver qué me falta de la regla que bloquea un nodo
  Para saber qué tengo que superar para llegar a él

  Esquema del escenario: El faltante de A y (B o C) sale del mismo evaluador que decide el gate
    Dado una unidad con los nodos A, B, C y X, donde X exige A y (B o C)
    Y un alumno inscripto en el roadmap de los profes
    Cuando el alumno supera los nodos "<superados>"
    Entonces el avance del alumno dice que para X le falta "<faltante>"

    Ejemplos:
      | superados | faltante    |
      | ninguno   | A y (B o C) |
      | A         | B o C       |
      | B         | A           |
      | B y C     | A           |
      | A y B     | nada        |
      | A y C     | nada        |
