# language: es
Característica: Nivel derivado del XP
  HU-38: el alumno ve su nivel en el curso y cuánto XP le falta para el siguiente,
  calculado desde student_course.total_xp con la curva PAR-09 de Backoffice.

  Antecedentes:
    Dado la curva de niveles con el nivel 2 en 500 XP y el nivel 3 en 1000 XP

  Escenario: Debajo del umbral ve su nivel y cuánto le falta
    Dado un alumno inscripto con 450 XP
    Cuando abre su HUD
    Entonces ve el nivel 1
    Y le faltan 50 XP para el siguiente nivel

  Escenario: Con XP justo en el umbral ve el nivel nuevo
    Dado un alumno inscripto con 500 XP
    Cuando abre su HUD
    Entonces ve el nivel 2
    Y le faltan 500 XP para el siguiente nivel

  Escenario: En el último nivel ve nivel máximo
    Dado un alumno inscripto con 1200 XP
    Cuando abre su HUD
    Entonces ve el nivel 3
    Y ve nivel máximo
