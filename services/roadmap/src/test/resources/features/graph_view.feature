# language: es
Característica: Grafo entero de un roadmap
  Como profesor y como alumno
  Quiero pedir el grafo del roadmap en una sola llamada
  Para dibujarlo con sus nodos, sus relaciones y sus unidades (HT-18, T-18.5)

  Antecedentes:
    Dado la unidad "Fundamentos" con los temas "Variables" y "Bucles" en el grafo
    Y "Bucles" pide completar "Variables"
    Y "Variables" se relaciona con "Bucles" con el tipo "related_to"

  Escenario: El profesor ve los nodos, las aristas y el layout
    Cuando el profesor pide el grafo del roadmap
    Entonces el grafo tiene los nodos "Variables" y "Bucles" en la unidad "Fundamentos"
    Y el grafo tiene una arista "requires" de "Variables" a "Bucles" que afecta el desbloqueo
    Y el grafo tiene una arista "related_to" de "Variables" a "Bucles" que no afecta el desbloqueo

  Escenario: Las posiciones guardadas viajan y las que faltan vienen vacías
    Dado "Variables" está en la posición 120, 40 del grafo
    Cuando el profesor pide el grafo del roadmap
    Entonces "Variables" está en 120, 40 y "Bucles" no tiene posición

  Escenario: El alumno no ve las aristas de un tipo oculto
    Dado el profesor oculta el tipo "related_to"
    Cuando el alumno pide el grafo del roadmap
    Entonces el grafo no tiene aristas "related_to"
    Y el grafo tiene una arista "requires" de "Variables" a "Bucles" que afecta el desbloqueo
    Y el layout no le dice qué tipos están ocultos

  Escenario: El profesor sigue viendo el tipo oculto para editarlo
    Dado el profesor oculta el tipo "related_to"
    Cuando el profesor pide el grafo del roadmap
    Entonces el grafo tiene una arista "related_to" de "Variables" a "Bucles" que no afecta el desbloqueo
    Y el layout marca oculto el tipo "related_to"

  Escenario: El grafo del curso es el de su roadmap principal
    Cuando el profesor pide el grafo del curso
    Entonces el grafo es el del roadmap del curso

  Escenario: Un profesor de otro curso no ve el grafo completo
    Dado un profesor que no es dueño del curso
    Cuando el profesor pide el grafo del roadmap
    Entonces el pedido del grafo se rechaza con 403 y el código ROADMAP_COURSE_NOT_OWNER

  Escenario: Un roadmap que no existe
    Cuando el profesor pide el grafo de un roadmap que no existe
    Entonces el pedido del grafo se rechaza con 404 y el código ROADMAP_NOT_FOUND_BY_ID
