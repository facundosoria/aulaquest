# language: es
@ranking-pagination
Característica: Ranking paginado del lado del servidor
  HU-24: la paginación es opcional y retrocompatible. Sin parámetros el ranking
  es el de siempre; con ellos el profesor recibe solo la ventana pedida, pero
  el puesto, el percentil, la zona y los cortes siguen siendo los de toda la
  cohorte. El alumno solo pagina la lista anónima.

  Escenario: Sin parámetros la respuesta no cambia y no trae metadatos de página
    Dado una cohorte de 12 alumnos para paginar el ranking
    Cuando el profesor dueño pide el ranking sin parámetros de página
    Entonces recibe las 12 filas y ningún metadato de página

  Escenario: El profesor pide una página del medio y conserva los puestos de la cohorte
    Dado una cohorte de 12 alumnos para paginar el ranking
    Cuando el profesor dueño pide la página 1 de tamaño 5
    Entonces recibe los puestos 6 a 10
    Y el total filtrado es 12 en 3 páginas y los inscriptos siguen siendo 12
    Y los cortes son los de toda la cohorte
    Y la zona de cada fila es la del ranking completo

  Escenario: Pedir una página que no existe devuelve una lista vacía con los totales
    Dado una cohorte de 12 alumnos para paginar el ranking
    Cuando el profesor dueño pide la página 9 de tamaño 5
    Entonces no recibe filas y el total filtrado es 12 en 3 páginas

  Escenario: La búsqueda por apellido filtra sin recalcular los puestos
    Dado una cohorte de 12 alumnos para paginar el ranking
    Y Users conoce al alumno del puesto 7 para paginar como "Camila" "Sosa"
    Cuando el profesor dueño busca "sosa"
    Entonces recibe solo al alumno del puesto 7 con el total filtrado en 1 y los inscriptos en 12

  Escenario: El profesor ordena por XP ascendente
    Dado una cohorte de 12 alumnos para paginar el ranking
    Cuando el profesor dueño pide ordenar por "xp,asc" con tamaño 3
    Entonces recibe los puestos 12, 11 y 10

  Escenario: Un parámetro inválido se rechaza
    Dado una cohorte de 12 alumnos para paginar el ranking
    Cuando el profesor dueño pide el tamaño 500
    Entonces el ranking responde 400 por parámetro inválido

  Escenario: La vista compacta conserva la posición del alumno aunque se pida una página
    Dado una cohorte de 12 alumnos para paginar el ranking
    Cuando el alumno del puesto 8 pide la página 0 de tamaño 4
    Entonces la lista trae 3 filas visibles de 12 inscriptos
    Y su fila y los dos puestos contiguos siguen visibles
