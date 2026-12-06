# language: es
Característica: Ventanas de los desafíos de una cohorte para el calendario docente
  #452: el inicio del profesor muestra un punto en cada día que cierra un desafío de
  sus cursos. En vez de pedir la ventana de cada desafío por separado, el front pide
  todas las de la cohorte de una vez, filtradas por el mes que muestra.

  Antecedentes:
    Dado una cohorte del calendario docente con su roadmap principal
    Y el profesor es dueño de la cohorte del calendario docente

  Escenario: El profesor ve los desafíos que cierran en el mes
    Dado el desafío "Bucles" abre el "2026-10-05" y cierra el "2026-10-20"
    Y el desafío "Arreglos" abre el "2026-11-10" y cierra el "2026-11-25"
    Cuando el profesor pide las ventanas de la cohorte del "2026-10-01" al "2026-11-01"
    Entonces el calendario docente muestra sólo el desafío "Bucles"
    Y el desafío "Bucles" cierra el "2026-10-20" en el calendario docente

  Escenario: Los desafíos salen ordenados por cierre
    Dado el desafío "Recursión" abre el "2026-10-01" y cierra el "2026-10-28"
    Y el desafío "Bucles" abre el "2026-10-05" y cierra el "2026-10-12"
    Cuando el profesor pide todas las ventanas de la cohorte
    Entonces el calendario docente muestra los desafíos "Bucles, Recursión" en ese orden

  Escenario: Un desafío sin fechas no aparece en el calendario
    Dado el desafío "Bucles" abre el "2026-10-05" y cierra el "2026-10-20"
    Y el desafío "Práctica libre" no tiene fechas
    Cuando el profesor pide todas las ventanas de la cohorte
    Entonces el calendario docente muestra sólo el desafío "Bucles"

  Escenario: La ventana del calendario es la misma que la del desafío de a uno
    Dado el desafío "Bucles" abre el "2026-10-05" y cierra el "2026-10-31" en una unidad de Courses que cierra el "2026-10-18"
    Cuando el profesor pide todas las ventanas de la cohorte
    Entonces la ventana de "Bucles" en el calendario docente coincide con su ventana de a uno

  Escenario: Con el Motor caído el calendario sigue mostrando las fechas
    Dado el desafío "Bucles" abre el "2026-10-05" y cierra el "2026-10-20"
    Y el Motor no responde al calendario docente
    Cuando el profesor pide todas las ventanas de la cohorte
    Entonces el calendario docente muestra sólo el desafío "Bucles"

  Escenario: Un profesor que no es dueño no ve las ventanas
    Dado el profesor no es dueño de la cohorte del calendario docente
    Cuando el profesor pide todas las ventanas de la cohorte
    Entonces el calendario docente se rechaza por falta de permiso

  Escenario: Un rango invertido se rechaza
    Cuando el profesor pide las ventanas de la cohorte del "2026-11-01" al "2026-10-01"
    Entonces el calendario docente se rechaza por rango inválido
