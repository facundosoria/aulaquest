# language: es
Característica: Varios roadmaps en un curso
  Como profesor dueño del curso
  Quiero habilitar y gestionar varios roadmaps en mi curso
  Para ofrecer recorridos distintos sin perder el progreso de mis alumnos

  Escenario: Con el ajuste apagado no se puede crear un segundo roadmap
    Dado un profesor dueño de un curso que ya tiene su roadmap principal
    Y el curso no tiene habilitados varios roadmaps
    Cuando creo el roadmap "Roadmap práctico"
    Entonces la creación se rechaza con 409 y un mensaje que pide habilitar varios roadmaps
    Y la lista de roadmaps del curso tiene solo "Roadmap principal"

  Escenario: Con el ajuste encendido el roadmap nuevo aparece en la lista
    Dado un profesor dueño de un curso que ya tiene su roadmap principal
    Y el curso tiene habilitados varios roadmaps
    Cuando creo el roadmap "Roadmap práctico"
    Entonces el roadmap se crea sin ser el principal
    Y la lista de roadmaps del curso tiene "Roadmap principal" y "Roadmap práctico"

  Escenario: Archivar un roadmap con alumnos avanzados lo oculta y conserva su progreso
    Dado un profesor dueño de un curso que ya tiene su roadmap principal
    Y el curso tiene habilitados varios roadmaps
    Y el roadmap "Roadmap práctico" con un alumno que completó un nodo y ganó 300 XP en él
    Cuando archivo el roadmap "Roadmap práctico"
    Entonces el roadmap archivado ya no se ve
    Y la lista de roadmaps del curso tiene solo "Roadmap principal"
    Y el alumno conserva en la base sus 300 XP y el nodo completado
