# language: es
Característica: Reconciliación de matrículas contra Courses
  Si un alumno no figura en Roadmap se consulta Courses una sola vez por cohorte;
  una caída de Courses nunca se confunde con "no matriculado".

  Escenario: Un alumno cuyo evento se perdió queda matriculado
    Dado una cohorte donde Courses reporta al alumno que Roadmap no conoce
    Cuando se resuelve la matrícula del alumno
    Entonces el alumno queda matriculado
    Y se leyó Courses 1 vez

  Escenario: Consultas repetidas de quien no está en la cohorte leen Courses una vez
    Dado una cohorte donde Courses no reporta al alumno
    Cuando se resuelve la matrícula del alumno
    Y se resuelve otra vez la matrícula del alumno
    Entonces el alumno no queda matriculado
    Y se leyó Courses 1 vez

  Escenario: Una caída de Courses no se recuerda
    Dado una cohorte donde Courses reporta al alumno que Roadmap no conoce
    Y Courses no responde al próximo pull
    Cuando se resuelve la matrícula del alumno con Courses caído
    Entonces la matrícula queda indisponible y no se escribió ninguna fila
    Cuando se resuelve la matrícula del alumno
    Entonces el alumno queda matriculado
