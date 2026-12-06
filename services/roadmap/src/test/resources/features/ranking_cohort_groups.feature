# language: es
@ranking_cohort_groups
Característica: El ranking es del curso por defecto y la comisión lo filtra
  HU-45 (P10, T-45.8): el ranking es de la cohorte por defecto y usa su XP,
  que el alumno comparte entre todas sus comisiones. La comisión es un filtro
  opcional que acota el ranking a los alumnos de esa comisión y recalcula los
  puestos dentro de ella, manteniendo el anonimato para los alumnos.

  Escenario: El profesor ve una sola vez al alumno que está en dos comisiones
    Dado una cohorte con el alumno "Ana" de 900 XP en las comisiones "2W1" y "2W2"
    Y el alumno "Beto" de 500 XP en la comisión "2W1"
    Cuando el profesor dueño consulta el ranking de la cohorte
    Entonces el ranking de la cohorte tiene 2 filas
    Y el alumno "Ana" aparece una sola vez, en el puesto 1 con 900 XP

  Escenario: El alumno de dos comisiones ve una sola fila propia, con la XP de la cohorte
    Dado una cohorte con el alumno "Ana" de 900 XP en las comisiones "2W1" y "2W2"
    Y el alumno "Caro" de 1200 XP en la comisión "2W2"
    Cuando el alumno "Ana" consulta el ranking de la cohorte
    Entonces su fila está en el puesto 2 de 2 con 900 XP
    Y su fila aparece una sola vez en la lista

  Escenario: Alumnos de comisiones distintas compiten en el mismo ranking
    Dado una cohorte con el alumno "Ana" de 400 XP en la comisión "2W1"
    Y el alumno "Beto" de 800 XP en la comisión "2W2"
    Y el alumno "Caro" de 600 XP sin comisión
    Cuando el profesor dueño consulta el ranking de la cohorte
    Entonces el ranking de la cohorte ordena así: "Beto", "Caro" y "Ana"

  Escenario: Dos alumnos empatados de comisiones distintas comparten el puesto
    Dado una cohorte con el alumno "Ana" de 900 XP en la comisión "2W1"
    Y el alumno "Beto" de 900 XP en la comisión "2W2"
    Cuando el profesor dueño consulta el ranking de la cohorte
    Entonces el ranking de la cohorte tiene 2 filas
    Y el alumno "Ana" aparece una sola vez, en el puesto 1 con 900 XP
    Y el alumno "Beto" aparece una sola vez, en el puesto 1 con 900 XP

  Escenario: Una cohorte sin comisiones tiene ranking igual
    Dado una cohorte con el alumno "Ana" de 700 XP sin comisión
    Y el alumno "Beto" de 300 XP sin comisión
    Cuando el alumno "Beto" consulta el ranking de la cohorte
    Entonces su fila está en el puesto 2 de 2 con 300 XP

  Escenario: Quitar a un alumno de una comisión no cambia el ranking
    Dado una cohorte con el alumno "Ana" de 900 XP en las comisiones "2W1" y "2W2"
    Y el alumno "Beto" de 500 XP en la comisión "2W1"
    Cuando el profesor dueño consulta el ranking de la cohorte
    Y el alumno "Ana" queda solo en la comisión "2W2"
    Y el profesor dueño consulta el ranking de la cohorte
    Entonces el ranking de la cohorte es el mismo que en la consulta anterior

  Escenario: El ranking responde aunque Courses no informe las comisiones
    Dado una cohorte con el alumno "Ana" de 900 XP en la comisión "2W1"
    Y las comisiones de Courses no responden
    Cuando el alumno "Ana" consulta el ranking de la cohorte
    Entonces su fila está en el puesto 1 de 1 con 900 XP

  Escenario: El alumno consulta el ranking de la cohorte sin filtro y ve a toda la cohorte
    Dado una cohorte con el alumno "Ana" de 900 XP en la comisión "2W1"
    Y el alumno "Beto" de 500 XP en la comisión "2W1"
    Y el alumno "Caro" de 1200 XP en la comisión "2W2"
    Cuando el alumno "Beto" consulta el ranking de la cohorte
    Entonces su fila está en el puesto 3 de 3 con 500 XP

  Escenario: El alumno consulta el ranking filtrando por su comisión y ve solo a su comisión anónima
    Dado una cohorte con el alumno "Ana" de 900 XP en la comisión "2W1"
    Y el alumno "Beto" de 500 XP en la comisión "2W1"
    Y el alumno "Caro" de 1200 XP en la comisión "2W2"
    Cuando el alumno "Beto" consulta el ranking de la cohorte filtrando por su comisión "2W1"
    Entonces su fila está en el puesto 2 de 2 con 500 XP
    Y su fila aparece una sola vez en la lista

  Escenario: El profesor dueño consulta el ranking de la cohorte filtrando por una comisión
    Dado una cohorte con el alumno "Ana" de 900 XP en la comisión "2W1"
    Y el alumno "Beto" de 500 XP en la comisión "2W1"
    Y el alumno "Caro" de 1200 XP en la comisión "2W2"
    Cuando el profesor dueño consulta el ranking de la cohorte filtrando por la comisión "2W1"
    Entonces el ranking de la cohorte tiene 2 filas
    Y el alumno "Ana" aparece una sola vez, en el puesto 1 con 900 XP
    Y el alumno "Beto" aparece una sola vez, en el puesto 2 con 500 XP

