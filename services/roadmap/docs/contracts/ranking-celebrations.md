# Celebraciones del podio

El emote equipado y la apariencia del personaje forman parte del avatar global del alumno.
Se conserva el contrato de `PUT /api/roadmap/students/me/avatar`: el cliente envía la
configuración completa, incluido `dance_id`, y la autorización sigue restringida al propio
alumno. No cambia el esquema de la base ni se crea un endpoint para leer avatares ajenos.

Las filas de los primeros tres puestos (incluidos empates) de los rankings de curso y roadmap
incluyen dos campos:

- `celebration_dance`: el emote equipado. Sus valores públicos son `samba`, `thriller`,
  `breakdance`, `thriller-3`, `thriller-4`, `salsa`, `swing`, `headspin`,
  `breakdance-ending`, `chapa-giratoria`, `taunt`, `pain-gesture`, `guitar`, `strut`,
  `fishing`, `shooting`, `goalkeeper-kick`, `soccer-header`, `hit-backwards`, `flip-kick`,
  `six-seven` y `belgrano-pirata`. Una configuración antigua, ausente o inválida usa `samba`.
- `celebration_avatar`: la apariencia del personaje, para que el podio lo muestre como el
  alumno lo armó. Solo lleva estos campos, en snake_case: `character_class`, `head_style`,
  `hair_style`, `hair_color`, `beard_style`, `beard_color`, `top_style`, `pants_style`,
  `shoes_style`, `shoes_color`, `show_cape`, `back_item`, `backpack_color`, `guitar_color`,
  `head_item`, `star_orbit_color`, `chicken_variant`, `robot_variant`, `show_helmet` y
  `show_hat`. Cada valor es un booleano o un id de catálogo o color
  (`^[A-Za-z0-9_#.-]{1,48}$`); lo demás se descarta. Se omite si el alumno no guardó avatar.

"Primeros tres puestos" se decide por la **posición** de la fila (`position <= 3`, `RankingCelebrations`): tras los cuatro
criterios de desempate (insignias, vidas perdidas, ejercicios completados y `xpReachedAt`), las filas que siguen
idénticas **comparten posición** (por ejemplo 1, 1, 3), y todas las filas con posición 1 a 3 reciben los campos.

Las filas de puestos posteriores no llevan ninguno de los dos campos.

El servidor consulta los avatares globales de los integrantes del podio en lote y extrae
exclusivamente esos campos de una lista permitida. La fila anónima mantiene su seudónimo y no
recibe el id del alumno, el JSON del avatar, datos de perfil ni texto libre. La apariencia es
cosmética y pública como el puesto en el podio: no modifica XP, notas, desempates ni permisos.

Los clientes anteriores ignoran los campos adicionales. Los clientes nuevos toleran su
ausencia: usan la celebración predeterminada y un personaje genérico hecho a partir del
seudónimo. Las marcas de página y los perfiles de staff conservan la celebración de la fila.
Una respuesta de respaldo `STALE` puede mostrar la última celebración de esa instantánea.

El front reproduce las animaciones solo tras una acción del usuario y respeta su preferencia
de movimiento reducido. El selector personal actualiza exclusivamente el avatar propio.

La interfaz denomina la colección «Emotes» e incluye bailes, gestos y acciones. Se mantienen
los nombres `dance_id` y `celebration_dance` para preservar compatibilidad con los avatares y
clientes anteriores; no se requiere migración de datos.
