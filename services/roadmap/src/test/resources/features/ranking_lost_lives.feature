# language: es
@ranking_lost_lives
Característica: Desempate del ranking por vidas perdidas
  HU-25: a igual XP e insignias, queda arriba quien perdió menos vidas
  (RF-RNK-11). El histórico de vidas es de Accounting; si no responde, el
  criterio queda neutro y el ranking se ve igual.

  Escenario: Quien perdió menos vidas queda arriba
    Dado una cohorte con "Ana" y "Beto" empatados en 600 XP
    Y Accounting informa que "Ana" perdió 3 vidas y "Beto" perdió 0
    Cuando el profesor dueño consulta el ranking con desempate
    Entonces el puesto 1 es de "Beto" y el puesto 2 es de "Ana"
    Y las dos filas informan el desempate por vidas perdidas

  Escenario: El alumno ve sus vidas perdidas
    Dado una cohorte con "Ana" y "Beto" empatados en 600 XP
    Y Accounting informa que "Ana" perdió 3 vidas y "Beto" perdió 0
    Cuando "Ana" consulta el ranking con desempate
    Entonces su fila está en el puesto 2 con 3 vidas perdidas

  Escenario: Con Accounting caído el ranking se ve y el dato viaja sin valor
    Dado una cohorte con "Ana" y "Beto" empatados en 600 XP
    Y Accounting no responde las vidas perdidas
    Cuando el profesor dueño consulta el ranking con desempate
    Entonces las dos filas comparten el puesto 1
    Y ninguna fila informa vidas perdidas
