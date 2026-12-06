# language: es
Característica: Progreso del alumno con el motivo de bloqueo de cada nodo
  Como alumno inscripto
  Quiero ver por qué un nodo no está disponible para mí
  Para saber qué me falta hacer antes de intentarlo

  Escenario: Nodo habilitado no tiene motivo de bloqueo
    Dado un alumno inscripto en el curso del progreso
    Y un desafío estándar sin bloqueos en el progreso
    Cuando el alumno consulta su progreso
    Entonces el nodo figura "enabled" con motivo vacío

  Escenario: Lectura obligatoria pendiente no bloquea el acceso al desafío
    Dado un alumno inscripto en el curso del progreso
    Y un desafío con una lectura obligatoria sin leer en el progreso
    Cuando el alumno consulta su progreso
    Entonces el nodo figura "enabled" con motivo vacío

  # La arista se crea antes de inscribir: agregar un prerrequisito congela los
  # desbloqueos ya alcanzados por los inscriptos (HU-13, CA4).
  Escenario: Prerrequisito sin superar bloquea con prerequisite_pending
    Dado un desafío con un prerrequisito sin superar en el progreso
    Y un alumno inscripto en el curso del progreso
    Cuando el alumno consulta su progreso
    Entonces el nodo figura "locked" con motivo "prerequisite_pending"

  Escenario: Cero vidas totales bloquea el estándar y habilita la recuperación
    Dado un alumno inscripto en el curso del progreso
    Y desafíos estándar y de recuperación en el progreso
    Y el alumno tiene cero vidas totales
    Cuando el alumno consulta su progreso
    Entonces el nodo estándar figura "locked" con motivo "no_lives"
    Y el nodo de recuperación figura "enabled" con motivo vacío

  Escenario: Con vidas libres la recuperación queda bloqueada (#236)
    Dado un alumno inscripto en el curso del progreso
    Y desafíos estándar y de recuperación en el progreso
    Y el alumno tiene vidas libres
    Cuando el alumno consulta su progreso
    Entonces el nodo figura "enabled" con motivo vacío
    Y el nodo de recuperación figura "locked" con motivo "lives_available"

  Escenario: Curso archivado bloquea con course_archived
    Dado un alumno inscripto en el curso del progreso
    Y un desafío estándar sin bloqueos en el progreso
    Y el curso del progreso está archivado
    Cuando el alumno consulta su progreso
    Entonces el nodo figura "locked" con motivo "course_archived"

  Escenario: Nodo deshabilitado por el docente bloquea con node_unavailable
    Dado un alumno inscripto en el curso del progreso
    Y un desafío estándar sin bloqueos en el progreso
    Y el docente deshabilitó ese nodo
    Cuando el alumno consulta su progreso
    Entonces el nodo figura "locked" con motivo "node_unavailable"

  Escenario: Alumno sin matrícula no recibe progreso
    Dado un alumno sin matrícula en el curso del progreso
    Y un desafío estándar sin bloqueos en el progreso
    Cuando el alumno consulta su progreso
    Entonces el progreso responde 403

  Escenario: Nodo completado no informa motivo aunque no queden vidas
    Dado un alumno inscripto en el curso del progreso
    Y un desafío estándar sin bloqueos en el progreso
    Y el alumno tiene cero vidas totales
    Y el alumno ya superó ese desafío
    Cuando el alumno consulta su progreso
    Entonces el nodo figura "completed" con motivo vacío
