# language: es
Característica: Material teórico por unidad
  Como alumno inscripto
  Quiero ver el material teórico de cada unidad del curso
  Para estudiar solo lo que ya tengo desbloqueado

  Escenario: Unidad desbloqueada muestra el material abrible
    Dado una unidad desbloqueada con material publicado en Courses
    Y un alumno inscripto en el curso del material
    Cuando el alumno pide el material del curso
    Entonces el pedido de material responde 200
    Y el material de la unidad 1 está "PUBLISHED" con título y URL de acceso

  Escenario: Unidad bloqueada oculta título y URL
    Dado una unidad bloqueada por prerrequisito con material publicado en Courses
    Y un alumno inscripto en el curso del material
    Cuando el alumno pide el material del curso
    Entonces el pedido de material responde 200
    Y el material de la unidad 1 está "LOCKED" sin título ni URL de acceso
    Y Courses no recibió ninguna llamada

  Escenario: Material que Courses no devuelve queda no disponible
    Dado una unidad desbloqueada con material ausente en Courses
    Y un alumno inscripto en el curso del material
    Cuando el alumno pide el material del curso
    Entonces el pedido de material responde 200
    Y el material de la unidad 1 está "NOT_AVAILABLE" sin título ni URL de acceso

  Escenario: Material en borrador se informa con su título pero sin URL de acceso
    Dado una unidad desbloqueada con material en borrador en Courses
    Y un alumno inscripto en el curso del material
    Cuando el alumno pide el material del curso
    Entonces el pedido de material responde 200
    Y el material de la unidad 1 está "DRAFT" con título pero sin URL de acceso

  Escenario: Varias unidades se piden a Courses en una sola llamada
    Dado una unidad desbloqueada con material publicado en Courses
    Y otra unidad desbloqueada con material publicado en Courses
    Y una unidad bloqueada por prerrequisito con material publicado en Courses
    Y un alumno inscripto en el curso del material
    Cuando el alumno pide el material del curso
    Entonces el pedido de material responde 200
    Y Courses recibió exactamente 1 llamada
    Y el material de la unidad 3 está "LOCKED" sin título ni URL de acceso

  Escenario: Courses caído deja el material no disponible sin romper la pantalla
    Dado una unidad desbloqueada con material publicado en Courses
    Y Courses no responde
    Y un alumno inscripto en el curso del material
    Cuando el alumno pide el material del curso
    Entonces el pedido de material responde 200
    Y el material de la unidad 1 está "NOT_AVAILABLE" sin título ni URL de acceso

  Escenario: Una unidad oculta no revela su nombre ni consulta su material
    Dado una unidad desbloqueada con material publicado en Courses
    Y la unidad del material está oculta al alumno
    Y un alumno inscripto en el curso del material
    Cuando el alumno pide el material del curso
    Entonces el pedido de material responde 200
    Y el listado de material no contiene unidades
    Y Courses no recibió ninguna llamada

  Escenario: Una subsección visible dentro de una unidad oculta tampoco revela material
    Dado una unidad desbloqueada con material publicado en Courses
    Y el material está en una subsección visible de una unidad oculta
    Y un alumno inscripto en el curso del material
    Cuando el alumno pide el material del curso
    Entonces el pedido de material responde 200
    Y el listado de material no contiene unidades
    Y Courses no recibió ninguna llamada

  Escenario: Una unidad visible antes de su apertura no expone el material
    Dado una unidad desbloqueada con material publicado en Courses
    Y la unidad del material todavía no abrió
    Y un alumno inscripto en el curso del material
    Cuando el alumno pide el material del curso
    Entonces el pedido de material responde 200
    Y el material de la unidad 1 está "LOCKED" sin título ni URL de acceso
    Y Courses no recibió ninguna llamada

  Escenario: Alumno no inscripto se rechaza por permiso
    Dado una unidad desbloqueada con material publicado en Courses
    Cuando el alumno pide el material del curso
    Entonces el pedido de material responde 403
