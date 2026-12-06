# generic-course-card

Card de curso para alumno, docente o administración: nivel, nombre, fechas, avance y vidas. No lleva input de variante: arcade/sobrio y claro/oscuro salen de los tokens del tema (`data-appearance`).

## Cuándo usarlo

> Componente de dominio TPI. Ver el [catálogo](../../README.md#componentes-de-dominio-tpi).

- Curso del alumno con su nivel, su avance y sus vidas.
- Grillas de cursos de docentes o administradores (omitiendo nivel, avance y vidas).

## Alternativas

- [`generic-content-card`](../content-card/content-card.md): otros listados, con banda de color y menú ⋮.
- [`generic-course-modal`](../course-modal/course-modal.md): la ficha completa de un curso.

## API

| Nombre              | Tipo                     | Default      |
| ------------------- | ------------------------ | ------------ |
| `title`             | `string` (requerido)     | —            |
| `level`             | `number \| null`         | `null`       |
| `dates`             | `string`                 | `''`         |
| `progress`          | `number \| null` (0–100) | `null`       |
| `progressLabel`     | `string`                 | `''`         |
| `lives`             | `number \| null`         | `null`       |
| `maxLives`          | `number \| null`         | `null`       |
| `status`            | `CourseStatus \| null`   | `null`       |
| `statusLabel`       | `string`                 | `''`         |
| `headingLevel`      | `2 \| 3 \| 4 \| 5 \| 6`  | `3`          |
| `href`              | `string \| null`         | `null`       |
| `levelLabel`        | `string`                 | `'Nivel'`    |
| `progressAriaLabel` | `string`                 | `'Progreso'` |
| `livesLabel`        | `string`                 | `'Vidas'`    |
| `opened`            | salida: `MouseEvent`     |              |

- **Avance.** `progress` se limita a 0–100. Con `null`, la barra y su leyenda bajo la barra no se renderizan. Cuando tiene valor, `progressLabel` es el texto que va bajo la barra (por ejemplo `45% · Faltan 550 XP`) y el `aria-valuetext` de la barra (`role="progressbar"` con nombre `progressAriaLabel`).
- **Barra según el tema.** En arcade son 10 segmentos y se llenan `round(progress / 10)` (45% pinta 5). En sobrio es una barra continua de ancho `progress%`. Las dos ocupan el ancho de la columna.
- **Nivel.** Con `null`, la caja de nivel y su nombre accesible no se renderizan. Cuando tiene valor, el cuadro de nivel es cuadrado en arcade y redondeado en sobrio. El texto visible ("NIVEL" + número) es su nombre accesible; cambialo con `levelLabel` si la app no está en español.
- **Vidas.** El bloque `3/3` solo se dibuja si `lives` y `maxLives` son distintos de `null` (con `0` se muestra). Lleva el nombre accesible `Vidas: 3/3` (`livesLabel`) y el corazón es decorativo: reutiliza el ícono `heart` de [`generic-icon`](../icon/icon.md) (en arcade se dibuja en píxeles, a 12px dentro de la caja de 16px).
- **Estado del curso.** `status` (`'draft' | 'published' | 'archived'`) dibuja un [`generic-course-status-badge`](../course-status-badge/course-status-badge.md) chico debajo del título, con los mismos tonos y textos (Borrador, Publicado, Archivado). Con `null` (default) no se dibuja, así que las cards de alumno no cambian. `statusLabel` reemplaza el texto visible, por ejemplo con la traducción de la app (si viene vacío o solo con espacios se usa el texto por defecto). Con `href`, el link apunta al badge con `aria-describedby`: al navegar con Tab se anuncia el título y después el estado (`Programación IV, link, Borrador`). El badge visible lleva `aria-hidden` para no leerse dos veces, y el encabezado y el texto que se copia siguen siendo solo el título. Sin `href`, el badge se lee justo después del título. El color no es la única señal porque el texto nombra el estado.
- **Fechas abajo.** Fechas, barra de avance y leyenda forman un bloque inferior. Si la grilla estira la card más alta que su contenido, ese bloque queda abajo a la izquierda y el espacio libre va entre el título y el bloque, así las fechas quedan alineadas entre cards con títulos de una y de dos líneas. Una card que no se estira se ve igual que antes. Vale también para la card de alumno: en una grilla que estira las filas, la fecha, la barra y la leyenda bajan y la caja de nivel queda arriba. Las vidas siguen arriba a la derecha, como en el diseño, porque comparten esa esquina con el título.
- **Vista sin estadísticas.** Con `level`, `progress` y `lives` en `null`, la card renderiza únicamente título, fechas, link y fondo de acento.
- Con `href` toda la card es el link y el título es su nombre accesible. Con router, usá `(opened)` para `preventDefault()` y navegar, pero ignorá los clics con modificadores (`ctrlKey`, `metaKey`, `shiftKey` o `button !== 0`).
- El título es un encabezado de nivel `headingLevel` (3 por defecto).
- La card usa `:host { display: grid }` y el contenedor interno llena el 100% del alto, adaptándose de forma pareja a la fila más alta en grillas CSS. Grilla sugerida: `repeat(auto-fill, minmax(min(22rem, 100%), 1fr))` con `gap: 1rem`.

## Uso

```html
<generic-course-card
  title="Programación IV"
  dates="10 mar - 20 jul 2026"
  [level]="5"
  [progress]="45"
  progressLabel="45% · Faltan 550 XP"
  [lives]="3"
  [maxLives]="3"
  href="/courses/12"
/>
```

Card de docente o administración, sin estadísticas y con estado:

```html
<generic-course-card
  title="Programación Orientada a Objetos y Patrones de Diseño"
  dates="10 mar - 20 jul 2026"
  status="draft"
  href="/courses/34"
/>
```
