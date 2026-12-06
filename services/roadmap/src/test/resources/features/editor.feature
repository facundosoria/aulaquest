# language: es
Característica: Editor del roadmap del curso
  Como profesor dueño de la cohorte
  Quiero gestionar secciones y nodos del roadmap
  Para armar el mapa del curso con validaciones claras y sin efectos parciales

  Escenario: Insertar en posición ocupada desplaza al resto
    Dado un profesor dueño de la cohorte
    Y dos secciones con tres nodos en posiciones 1 a 3
    Cuando consulto el roadmap del curso
    Entonces las secciones quedan en orden con la segunda primera
    Y los nodos de la primera quedan en posiciones 1 y 2

  Escenario: Nombre duplicado, corto o posición cero se rechazan
    Dado un profesor dueño de la cohorte
    Y una sección existente
    Cuando creo una sección con nombre repetido, corto o posición cero
    Entonces cada alta se rechaza con mensaje claro
    Y el roadmap sigue con una sola sección

  Escenario: El dueño escribe sin trabas
    Dado un profesor dueño de la cohorte
    Cuando crea una sección
    Entonces la sección existe en el roadmap

  Escenario: El profesor ajeno recibe 403 sin cambios
    Dado un profesor que no es dueño de la cohorte
    Cuando intenta crear una sección
    Entonces recibe 403
    Y el curso sigue sin roadmap

  Escenario: Dar de baja un nodo conserva XP y retira el aprobado
    Dado un profesor dueño de la cohorte
    Y un alumno que superó un desafío con 500 XP
    Cuando doy de baja el nodo
    Entonces el alumno conserva 500 XP
    Y el nodo deja de estar marcado como superado

  Escenario: Un ciclo de tres nodos se rechaza
    Dado un profesor dueño de la cohorte
    Y tres nodos donde a exige b y b exige c
    Cuando c exige a
    Entonces se rechaza con 409 y mensaje de ciclo
    Y c sigue sin prerrequisitos

  Escenario: Desafío desconocido se rechaza y Motor caído da 503
    Dado un profesor dueño de la cohorte
    Y una sección existente
    Cuando doy de alta un nodo con un desafío que el Motor no conoce
    Entonces se rechaza con 404 y mensaje del catálogo
    Cuando el Motor no responde y doy de alta otro nodo
    Entonces el alta falla con 503

  Escenario: Nodo no disponible bloquea el inicio sin tocar el progreso
    Dado un profesor dueño de la cohorte
    Y un desafío superado que el profesor marca no disponible
    Cuando el alumno pide iniciar el nodo
    Entonces se rechaza con 403 y mensaje de no disponible
    Y el alumno conserva 500 XP y el nodo superado

  Escenario: Editar el nombre no revierte el superado
    Dado un profesor dueño de la cohorte
    Y un alumno que superó un desafío con 500 XP
    Cuando edito el nombre del nodo
    Entonces el alumno conserva 500 XP
    Y el nodo sigue marcado como superado

  Escenario: Cambiar la política de vidas no revierte el superado
    Dado un profesor dueño de la cohorte
    Y un alumno que superó un desafío con 500 XP
    Cuando cambio la política de vidas del nodo
    Entonces el alumno conserva 500 XP
    Y el nodo sigue marcado como superado

  Escenario: Marcar no disponible y volver a disponible no toca el progreso
    Dado un profesor dueño de la cohorte
    Y un alumno que superó un desafío con 500 XP
    Cuando marco el nodo no disponible y lo vuelvo a disponible
    Entonces el alumno conserva 500 XP y el nodo superado

  Escenario: Editar el nombre deja registro con autoría y campos
    Dado un profesor dueño de la cohorte
    Y un alumno que superó un desafío con 500 XP
    Cuando edito el nombre del nodo
    Entonces el log trae una edición mía con name

  Escenario: Cambiar vidas con un superado cuenta un afectado
    Dado un profesor dueño de la cohorte
    Y un alumno que superó un desafío con 500 XP
    Cuando cambio la política de vidas del nodo
    Entonces el log cuenta un alumno afectado
