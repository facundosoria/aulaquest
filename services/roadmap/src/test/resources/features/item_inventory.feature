# language: es
Característica: Inventario del alumno en el roadmap
  El alumno ve los ítems que tiene en el curso tal como los informa Accounting,
  y Roadmap solo lee: no compra ni equipa.

  Escenario: El alumno ve sus ítems reales con efecto, estado y cargas
    Dado un alumno inscripto con un ítem comprado en el Mercado
    Cuando el alumno abre su inventario en el roadmap
    Entonces ve el ítem con su efecto y su estado reales
    Y la respuesta informa que el dato está vigente

  Escenario: La consulta del inventario no cambia ningún estado
    Dado un alumno inscripto con un ítem comprado en el Mercado
    Cuando el alumno abre su inventario dos veces
    Entonces las dos respuestas traen los mismos ítems en el mismo estado
    Y la consulta no modifica el estado persistido

  Escenario: Accounting sin respuesta muestra el último dato con aviso
    Dado un alumno inscripto que ya consultó su inventario
    Y el servicio de inventario deja de estar disponible
    Cuando el alumno vuelve a consultar su inventario
    Entonces ve el último dato conocido con aviso de desactualización
    Y el alumno puede seguir leyendo su inventario

  Escenario: Sin ningún dato conocido la respuesta es 503 y no un inventario vacío
    Dado un alumno inscripto que nunca consultó su inventario
    Y el servicio de inventario deja de estar disponible
    Cuando el alumno consulta su inventario
    Entonces la respuesta es 503 y no lista ningún ítem

  Escenario: Un alumno no matriculado no ve ítems
    Dado un alumno que no está matriculado en el curso
    Cuando el alumno abre su inventario en el roadmap
    Entonces la respuesta es 403 y no lista ningún ítem

  Escenario: Un cambio de equipado hecho en Accounting se ve en la próxima consulta
    Dado un alumno inscripto que ve su inventario
    Y Accounting informa que su ítem ya no está equipado
    Cuando el alumno vuelve a consultar su inventario
    Entonces ve el estado nuevo del ítem sin pasar por el roadmap
