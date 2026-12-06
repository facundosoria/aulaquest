# language: es
Característica: Avance de lectura obligatoria de la unidad
  HU-19, T-19.1: el alumno ve cuánto contenido obligatorio de la unidad ya leyó,
  reutilizando el mismo cálculo que usa el gate para content_not_read (HU-15).

  Escenario: Unidad con lectura parcial
    Dado una unidad con 3 contenidos obligatorios
    Y un alumno inscripto que leyó 1 de esos contenidos
    Cuando consulta el avance de lectura de la unidad
    Entonces ve 1 de 3 obligatorios leídos
    Y la unidad no está completa

  Escenario: Unidad con toda la lectura obligatoria completa
    Dado una unidad con 2 contenidos obligatorios
    Y un alumno inscripto que leyó 2 de esos contenidos
    Cuando consulta el avance de lectura de la unidad
    Entonces ve 2 de 2 obligatorios leídos
    Y la unidad está completa

  Escenario: Unidad sin contenido obligatorio
    Dado una unidad sin contenido obligatorio
    Y un alumno inscripto
    Cuando consulta el avance de lectura de la unidad
    Entonces ve 0 de 0 obligatorios leídos
    Y la unidad está completa
