# language: es
@ranking
Característica: Ranking de la cohorte según el rol
  El alumno recibe las filas que autoriza la configuración del curso.

  Escenario: El alumno ve su fila y los puestos contiguos de un curso sin obligatorios
    Dado una cohorte con 12 alumnos inscriptos en el ranking
    Cuando el alumno del puesto 5 abre el ranking
    Entonces ve su fila identificada en el puesto 5
    Y ve su puesto y los dos puestos contiguos
    Y no hay corte P90 y el corte P10 está en el puesto 12
    Y la respuesta solo identifica al alumno que consulta

  Escenario: El profesor dueño ve a todos identificados
    Dado una cohorte con 12 alumnos inscriptos en el ranking
    Cuando el profesor dueño abre el ranking
    Entonces ve a los 12 alumnos identificados

  Escenario: Con menos de 10 inscriptos no se muestran percentiles
    Dado una cohorte con 8 alumnos inscriptos en el ranking
    Cuando el alumno del puesto 1 abre el ranking
    Entonces ve su fila identificada en el puesto 1
    Y no se muestran cortes ni zonas

  Escenario: Un alumno a mitad de tabla solo recibe datos de los puestos cercanos
    Dado una cohorte con 24 alumnos inscriptos en el ranking
    Cuando el alumno del puesto 12 abre el ranking
    Entonces ve su puesto y los dos puestos contiguos
    Y la respuesta solo identifica al alumno que consulta

  Escenario: Un profesor que no es dueño de la cohorte no ve el ranking
    Dado una cohorte con 12 alumnos inscriptos en el ranking
    Cuando un profesor que no es dueño abre el ranking
    Entonces el ranking responde 403

  Escenario: Un alumno sin matrícula en la cohorte no ve el ranking
    Dado una cohorte con 12 alumnos inscriptos en el ranking
    Cuando un alumno sin matrícula abre el ranking
    Entonces el ranking responde 403

  Escenario: El profesor ve el nombre de los alumnos que Users conoce
    Dado una cohorte con 3 alumnos inscriptos en el ranking
    Y Users conoce al alumno del puesto 1 como "Camila" "Sosa"
    Cuando el profesor dueño abre el ranking
    Entonces la fila del puesto 1 muestra a "Camila" "Sosa"
    Y la fila del puesto 2 se muestra como "Estudiante #02"

  Escenario: El profesor ve el ranking aunque Users esté caído
    Dado una cohorte con 3 alumnos inscriptos en el ranking
    Y Users no responde los perfiles
    Cuando el profesor dueño abre el ranking
    Entonces ve a los 3 alumnos identificados
    Y la fila del puesto 1 se muestra como "Estudiante #01"

  Escenario: Con el nombre oculto el alumno recibe su ranking sin la identidad de los demás
    Dado una cohorte con 12 alumnos inscriptos en el ranking
    Y el profesor oculta a los compañeros "NAME"
    Cuando el alumno del puesto 5 abre el ranking
    Entonces ve su fila identificada en el puesto 5
    Y las filas de los compañeros no traen "student_id"
    Y las filas de los compañeros no traen "profile"
    Y su propia fila trae "student_id"

  Escenario: Ocultar el estado también oculta los ejercicios completados de los compañeros
    Dado una cohorte con 12 alumnos inscriptos en el ranking
    Y el profesor oculta a los compañeros "STATE"
    Cuando el alumno del puesto 5 abre el ranking
    Entonces las filas de los compañeros no traen "stats.completed_exercises"
    Y las filas de los compañeros no traen "stats.lost_lives"
    Y las filas de los compañeros no traen "zone"
    Y su propia fila trae "stats.completed_exercises"

  Escenario: Un campo oculto guardado que ya no existe no rompe el ranking
    Dado una cohorte con 12 alumnos inscriptos en el ranking
    Y la configuración del curso guarda los campos ocultos "NAME,CAMPO_VIEJO"
    Cuando el alumno del puesto 5 abre el ranking
    Entonces ve su fila identificada en el puesto 5
    Y las filas de los compañeros no traen "student_id"
    Y las filas de los compañeros no traen "profile"
