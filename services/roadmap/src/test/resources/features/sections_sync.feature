# language: es
Característica: Sincronización de las unidades con las secciones de Courses
  Como profesor dueño de la cohorte
  Quiero anclar las unidades del roadmap a las secciones de Courses
  Para mantener la estructura sincronizada sin perder el progreso

  Escenario: Alta de unidades ancladas sin tocar las manuales
    Dado un profesor dueño de la cohorte
    Y una unidad manual "Manual" con un nodo
    Y Courses devuelve dos secciones "Unidad 1" y "Unidad 2"
    Cuando sincronizo las unidades
    Entonces el job de sincronización terminó en DONE
    Y el roadmap tiene 3 unidades
    Y las unidades sincronizadas son "Unidad 1" y "Unidad 2"
    Y la unidad manual "Manual" conserva su nodo

  Escenario: Renombrar una sección no toca sus nodos
    Dado un profesor dueño de la cohorte
    Y Courses devuelve la sección "Unidad 1"
    Y las unidades ya están sincronizadas
    Y agrego un nodo a la unidad sincronizada "Unidad 1"
    Cuando Courses renombra la sección a "Unidad 1 renovada" y sincronizo
    Entonces la unidad sincronizada se llama "Unidad 1 renovada"
    Y la unidad sincronizada conserva su nodo

  Escenario: Sincronizar dos veces no duplica
    Dado un profesor dueño de la cohorte
    Y Courses devuelve la sección "Unidad 1"
    Y las unidades ya están sincronizadas
    Cuando sincronizo las unidades otra vez
    Entonces el roadmap sigue con una sola unidad

  Escenario: Courses caído no cambia el roadmap
    Dado un profesor dueño de la cohorte
    Y Courses devuelve la sección "Unidad 1"
    Y las unidades ya están sincronizadas
    Cuando Courses no responde y sincronizo
    Entonces el job falla con 503 y el roadmap sigue con una sola unidad

  Escenario: Lista vacía no da de baja nada
    Dado un profesor dueño de la cohorte
    Y Courses devuelve la sección "Unidad 1"
    Y las unidades ya están sincronizadas
    Y agrego un nodo a la unidad sincronizada "Unidad 1"
    Cuando Courses devuelve lista vacía y sincronizo
    Entonces el roadmap sigue con una unidad "Unidad 1" que conserva su nodo

  # HU-17: una sección que desaparece del catálogo activo de Courses da de
  # baja lógica su unidad, sus nodos y sus aristas; nada se borra físicamente
  # y el progreso del alumno se conserva (G10-E1).
  Escenario: Sección que desaparece da de baja su unidad conservando el progreso
    Dado un profesor dueño de la cohorte
    Y Courses devuelve dos secciones "Unidad 1" y "Unidad 2"
    Y las unidades ya están sincronizadas
    Y agrego un nodo a la unidad sincronizada "Unidad 1"
    Y agrego un nodo de contenido a la unidad sincronizada "Unidad 2"
    Y un alumno inscripto en la cohorte
    Y el alumno lee el nodo de contenido de la unidad "Unidad 2"
    Cuando Courses quita la sección "Unidad 2" y sincronizo
    Entonces el roadmap tiene solo la unidad "Unidad 1"
    Y la unidad "Unidad 1" conserva su nodo
    Y el alumno conserva la lectura que hizo en la unidad "Unidad 2"

  # HU-17: si Courses vuelve a publicar la sección, la unidad se reactiva con
  # el mismo nodo y el progreso del alumno intacto, sin crear una unidad nueva.
  Escenario: La sección que vuelve reactiva su unidad y su progreso
    Dado un profesor dueño de la cohorte
    Y Courses devuelve dos secciones "Unidad 1" y "Unidad 2"
    Y las unidades ya están sincronizadas
    Y agrego un nodo de contenido a la unidad sincronizada "Unidad 2"
    Y un alumno inscripto en la cohorte
    Y el alumno lee el nodo de contenido de la unidad "Unidad 2"
    Cuando Courses quita la sección "Unidad 2" y sincronizo
    Y Courses vuelve a publicar la sección "Unidad 2" y sincronizo
    Entonces el roadmap tiene 2 unidades
    Y la unidad "Unidad 2" recupera su nodo de contenido
    Y el alumno ve completa la unidad "Unidad 2"

  # A nivel de sync, 401/403/5xx/caída llegan como indisponibilidad; la
  # distinción por código está en HttpCourseSectionsClientTest.
  Escenario: Courses rechaza la lectura y no cambia el roadmap
    Dado un profesor dueño de la cohorte
    Y Courses devuelve la sección "Unidad 1"
    Y las unidades ya están sincronizadas
    Cuando Courses rechaza la lectura y sincronizo
    Entonces el job falla con 503 y el roadmap sigue con una sola unidad
