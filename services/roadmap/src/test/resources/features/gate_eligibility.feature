# language: es
Característica: Gate de elegibilidad antes de crear un intento
  Motor consulta un Gate idempotente; una caída de un origen es un bloqueo con motivo, nunca un 503.

  Escenario: Alumno habilitado y consulta idempotente
    Dado un alumno inscripto para evaluar el Gate
    Y un desafío estándar sin bloqueos para el Gate
    Cuando Motor consulta dos veces la elegibilidad
    Entonces ambas respuestas del Gate son habilitadas
    Y las consultas de elegibilidad no modifican el estado persistido

  Escenario: Alumno no matriculado
    Dado un alumno no matriculado para evaluar el Gate
    Y un desafío estándar sin bloqueos para el Gate
    Cuando Motor consulta la elegibilidad del desafío estándar
    Entonces el Gate responde 200 con motivo "not_enrolled"

  Escenario: Curso archivado
    Dado un alumno inscripto para evaluar el Gate
    Y un desafío estándar de un curso archivado
    Cuando Motor consulta la elegibilidad del desafío estándar
    Entonces el Gate responde 200 con motivo "course_archived"

  Escenario: La lectura obligatoria no reemplaza el prerrequisito explícito
    Dado un alumno inscripto para evaluar el Gate
    Y un desafío con contenido obligatorio y prerrequisito pendientes
    Cuando Motor consulta antes y después de registrar la lectura requerida
    Entonces el primer motivo es "prerequisite_pending" y el segundo "prerequisite_pending"

  Escenario: Vidas, recuperación y degradación técnica
    Dado un alumno inscripto para evaluar el Gate
    Y desafíos estándar y de recuperación con cero vidas totales
    Cuando Motor consulta ambos desafíos y luego Accounting deja de estar disponible
    Entonces el estándar devuelve "no_lives" y recuperación queda habilitada
    Y la caída de Accounting devuelve "origin_unavailable" sin habilitar el Gate

  Escenario: La recuperación con vidas libres queda bloqueada (#236)
    Dado un alumno inscripto para evaluar el Gate
    Y un desafío de recuperación con vidas libres
    Cuando Motor consulta la elegibilidad del desafío de recuperación
    Entonces el Gate responde 200 con motivo "lives_available"

  Escenario: El alumno con lectura pendiente consulta el prerrequisito explícito (HU-48)
    Dado un alumno inscripto para evaluar el Gate
    Y un desafío con contenido obligatorio y prerrequisito pendientes
    Cuando el alumno consulta con su sesión la elegibilidad del desafío
    Entonces el alumno recibe el motivo "prerequisite_pending"
    Y las consultas de elegibilidad no modifican el estado persistido

  Escenario: El alumno habilitado recibe la misma decisión que el Motor (HU-48)
    Dado un alumno inscripto para evaluar el Gate
    Y un desafío estándar sin bloqueos para el Gate
    Cuando el alumno consulta con su sesión la elegibilidad del desafío
    Entonces el alumno queda habilitado con el tipo de intento "NORMAL"

  Escenario: Un alumno de otro curso recibe solo el motivo
    Dado un alumno no matriculado para evaluar el Gate
    Y un desafío estándar sin bloqueos para el Gate
    Cuando el alumno consulta con su sesión la elegibilidad del desafío
    Entonces el alumno recibe el motivo "not_enrolled"
    Y la respuesta del alumno no incluye datos del desafío

  Escenario: Un alumno de otro curso no ve que el desafío fue dado de baja
    Dado un alumno no matriculado para evaluar el Gate
    Y un desafío estándar sin bloqueos para el Gate
    Y el Motor dio de baja el desafío estándar
    Cuando el alumno consulta con su sesión la elegibilidad del desafío
    Entonces el alumno recibe el motivo "not_enrolled"
    Y la respuesta del alumno no incluye datos del desafío

  Escenario: Un alumno de otro curso no descubre un desafío apagado
    Dado un alumno no matriculado para evaluar el Gate
    Y un desafío estándar sin bloqueos para el Gate
    Y el profesor apagó el desafío estándar
    Cuando el alumno consulta con su sesión la elegibilidad del desafío
    Entonces el alumno recibe el motivo "not_enrolled"
    Y la respuesta del alumno no incluye datos del desafío

  Escenario: El alumno inscripto sigue viendo que el desafío fue dado de baja
    Dado un alumno inscripto para evaluar el Gate
    Y un desafío estándar sin bloqueos para el Gate
    Y el Motor dio de baja el desafío estándar
    Cuando el alumno consulta con su sesión la elegibilidad del desafío
    Entonces el alumno recibe el motivo "challenge_unavailable"

  Escenario: Un servicio no puede usar el pre-chequeo del alumno (HU-48)
    Dado un alumno inscripto para evaluar el Gate
    Y un desafío estándar sin bloqueos para el Gate
    Cuando un servicio consulta el pre-chequeo del alumno
    Entonces el pre-chequeo del alumno responde 403
