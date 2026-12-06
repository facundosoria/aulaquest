# language: es
@ranking_order
Característica: El profesor elige si el ranking ordena por XP o por notas
  HU-45 (CA5, T-45.11): el ranking del curso ordena según el ajuste
  ranking_order de su roadmap principal. En modo notas manda el promedio de la
  mejor nota de cada desafío; quien no tiene ninguna nota va al final.

  Escenario: Cambiar el ajuste a notas reordena la misma cohorte
    Dado un curso cuyo roadmap principal ordena el ranking por "XP"
    Y el alumno "Ana" con 1000 XP y una nota de 50
    Y el alumno "Beto" con 200 XP y una nota de 95
    Cuando el profesor dueño pide el ranking del curso
    Entonces el ranking del curso queda así: "Ana", "Beto"
    Cuando el profesor cambia el orden del ranking a "SCORE"
    Y el profesor dueño pide el ranking del curso
    Entonces el ranking del curso queda así: "Beto", "Ana"
    Y el ranking del curso informa el orden "SCORE"

  Escenario: En modo notas el alumno sin notas queda al final
    Dado un curso cuyo roadmap principal ordena el ranking por "SCORE"
    Y el alumno "Ana" con 100 XP y una nota de 60
    Y el alumno "Beto" con 2000 XP y sin notas
    Y el alumno "Caro" con 50 XP y una nota de 80
    Cuando el profesor dueño pide el ranking del curso
    Entonces el ranking del curso queda así: "Caro", "Ana", "Beto"
    Y el alumno "Beto" figura sin promedio de notas
