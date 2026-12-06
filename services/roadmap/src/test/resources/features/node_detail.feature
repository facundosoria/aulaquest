# language: es
Característica: Detalle de un nodo de contenido
  Como alumno inscripto
  Quiero abrir el detalle de un nodo de contenido
  Para saber si está desbloqueado para mí

  Escenario: Unidad desbloqueada muestra el detalle completo
    Dado un alumno inscripto en el curso
    Y un nodo de contenido desbloqueado del curso
    Cuando el alumno abre el detalle del nodo
    Entonces la respuesta es 200 con estado "UNLOCKED"
    Y el detalle incluye título, tipo, obligatoriedad y lectura propia

  Escenario: Unidad bloqueada oculta el material
    Dado un nodo de contenido bloqueado del curso
    Y un alumno inscripto en el curso
    Cuando el alumno abre el detalle del nodo
    Entonces la respuesta es 200 con estado "LOCKED"
    Y el detalle solo trae el id sin título ni material

  Escenario: Nodo de otro curso se rechaza por permiso
    Dado un alumno autenticado
    Y un nodo de contenido de otro curso
    Cuando el alumno intenta abrir el detalle del nodo
    Entonces la respuesta es 403

  Escenario: Nodo desbloqueado con material real muestra el material publicado
    Dado un alumno inscripto en el curso
    Y un nodo de contenido desbloqueado con material publicado en Courses
    Cuando el alumno abre el detalle del nodo
    Entonces la respuesta es 200 con estado "UNLOCKED"
    Y el material del detalle está "PUBLISHED" con título, tipo y URL de acceso

  Escenario: Nodo de una unidad bloqueada no trae material ni consulta a Courses
    Dado un nodo de contenido bloqueado con material publicado en Courses
    Y un alumno inscripto en el curso
    Cuando el alumno abre el detalle del nodo
    Entonces la respuesta es 200 con estado "LOCKED"
    Y el detalle solo trae el id sin título ni material
    Y Courses no recibió ninguna llamada

  Escenario: Material despublicado conserva el nodo desbloqueado y la lectura
    Dado un alumno inscripto en el curso
    Y un nodo de contenido desbloqueado con material ausente en Courses
    Y el alumno ya leyó el nodo
    Cuando el alumno abre el detalle del nodo
    Entonces la respuesta es 200 con estado "UNLOCKED"
    Y el material del detalle está "NOT_AVAILABLE" sin URL de acceso
    Y el material del detalle trae solo el contenido vinculado y el estado
    Y la lectura propia sigue registrada

  Escenario: Material en borrador se informa sin URL de acceso
    Dado un alumno inscripto en el curso
    Y un nodo de contenido desbloqueado con material en borrador en Courses
    Cuando el alumno abre el detalle del nodo
    Entonces la respuesta es 200 con estado "UNLOCKED"
    Y el material del detalle está "DRAFT" sin URL de acceso

  Escenario: Nodo sin material vinculado responde sin bloque de material
    Dado un alumno inscripto en el curso
    Y un nodo de contenido desbloqueado sin material vinculado
    Cuando el alumno abre el detalle del nodo
    Entonces la respuesta es 200 con estado "UNLOCKED"
    Y el detalle no trae bloque de material
    Y Courses no recibió ninguna llamada

  Escenario: Courses caído deja el detalle abierto con el material no disponible
    Dado un alumno inscripto en el curso
    Y un nodo de contenido desbloqueado con material publicado en Courses
    Y Courses está caído
    Cuando el alumno abre el detalle del nodo
    Entonces la respuesta es 200 con estado "UNLOCKED"
    Y el material del detalle está "NOT_AVAILABLE" sin URL de acceso
    Y el material del detalle trae solo el contenido vinculado y el estado
