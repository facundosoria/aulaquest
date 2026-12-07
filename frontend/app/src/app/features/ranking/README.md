# Ranking — el equipo del módulo / Roadmap

Este módulo pertenece al dominio de ranking/XP de Roadmap, aunque tiene su ruta y carpeta
propias. `ranking.providers.ts` conecta `RankingDataPort` con `HttpRankingAdapter`, que consulta
el backend `/api/roadmap`. Los proveedores compartidos también se usan desde Roadmap.

## Fuentes y límites

- `data-access/`: modelos, puerto y adaptador HTTP de ranking.
- `domain/ranking.rules.ts`: presentación y agrupación de resultados; no calcula el XP ganado.
- `pages/`: lectura y coordinación de la pantalla.
- `ui/`: tabla, selección del curso y presentación del podio.
- La sesión, conversión HTTP de nombres y componentes genéricos pertenecen a los módulos
  compartidos. Este relevamiento no modifica esas implementaciones ni otros grupos.

## Audio y respuestas tardías

`PodiumScore` crea el audio al solicitar `enable()`. Las llamadas de reproducción pueden
resolver o fallar después de `stop()`, `dispose()` o una solicitud más reciente. Solo la
revisión vigente puede cambiar el estado de reproducción. La confirmación de una llamada
vieja no debe pausar el audio que ahora pertenece a otra solicitud.

Las nueve regresiones de `podium-score.spec.ts` cubren creación diferida, reproducción y
rechazo, superposición de llamadas, descarte y recreación de audio, parada y rechazos tardíos
de reanudación/cue. Usan un doble de audio determinista; no reproducen sonido ni prueban
restricciones reales de autoplay de un navegador. Los nueve casos pasaron dentro de 68 tests
de ranking sobre la base anterior; la publicación requiere repetir los controles en la base integrada.

## Validación

El script del relevamiento permite ejecutar la suite nueva junto con las suites existentes
del componente de podio y las reglas de ranking, seguido de los controles del front. `verify`
y tests son fases separadas. No se ejecuta `ng build` local ni se certifica el despliegue con
estos resultados. Cada corrida registra la base y los hashes de los archivos comprobados.
