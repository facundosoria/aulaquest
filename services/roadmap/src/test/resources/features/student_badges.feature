# language: es
Característica: Vista de mis insignias
  HU-22: el alumno ve las insignias que ganó en el curso, con su fecha, y las
  que le faltan, con su criterio. Un alumno solo puede ver las propias.

  Escenario: Un alumno con 2 insignias las ve con su fecha
    Dado un alumno con 2 insignias ganadas en el curso
    Cuando abre sus insignias
    Entonces ve 2 insignias ganadas con su fecha

  Escenario: Un alumno sin insignias ve el estado vacío
    Dado un alumno inscripto sin insignias ganadas
    Cuando abre sus insignias
    Entonces no ve insignias ganadas
    Y ve la insignia pendiente con su criterio

  Escenario: Otro alumno no puede ver las insignias del primero
    Dado un alumno con 2 insignias ganadas en el curso
    Cuando otro alumno consulta sus insignias
    Entonces la consulta de insignias se rechaza con 403
