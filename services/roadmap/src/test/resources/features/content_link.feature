# language: es
Característica: Vincular un nodo de contenido al material de Courses
  Como profesor dueño de la cohorte
  Quiero vincular un nodo de lectura a un material de la sección de Courses de su unidad
  Para que el alumno lea desde el recorrido el material que publiqué en Cursos

  Escenario: Un material publicado de la sección se vincula
    Dado un profesor dueño de la cohorte
    Y un nodo de contenido en una unidad sincronizada con Courses
    Y un material publicado en la sección de Courses de la unidad
    Cuando vinculo el nodo a ese material
    Entonces el vínculo responde 200
    Y el nodo queda vinculado a ese material
    Y el recorrido muestra el material vinculado en el nodo
    Y la vinculación consultó a Courses 1 vez

  Escenario: Un material en borrador se rechaza
    Dado un profesor dueño de la cohorte
    Y un nodo de contenido en una unidad sincronizada con Courses
    Y un material en borrador en la sección de Courses de la unidad
    Cuando vinculo el nodo a ese material
    Entonces el vínculo responde 409 con el mensaje "no está publicado"
    Y el nodo queda sin material vinculado

  Escenario: Un material de otra cohorte se rechaza
    Dado un profesor dueño de la cohorte
    Y un nodo de contenido en una unidad sincronizada con Courses
    Y un material publicado en una sección de otra cohorte
    Cuando vinculo el nodo a ese material
    Entonces el vínculo responde 404 con el mensaje "no está en la sección"
    Y el nodo queda sin material vinculado

  Escenario: Una unidad sin sincronizar no se vincula ni consulta a Courses
    Dado un profesor dueño de la cohorte
    Y un nodo de contenido en una unidad sin sincronizar con Courses
    Y un material publicado en una sección de otra cohorte
    Cuando vinculo el nodo a ese material
    Entonces el vínculo responde 409 con el mensaje "sincroniz"
    Y el nodo queda sin material vinculado
    Y la vinculación consultó a Courses 0 veces

  Escenario: Con Courses caído no se vincula
    Dado un profesor dueño de la cohorte
    Y un nodo de contenido en una unidad sincronizada con Courses
    Y un material publicado en la sección de Courses de la unidad
    Y Courses está caído al vincular
    Cuando vinculo el nodo a ese material
    Entonces el vínculo responde 503
    Y el nodo queda sin material vinculado
