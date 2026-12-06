# generic-content-card

Una sola card para todos los listados (cursos, desafíos, tienda, inventario, archivo): banda de color, título, subtítulo, detalle opcional y menú ⋮. Se arma sobre `generic-card`, así que arcade/sobrio y claro/oscuro salen de los tokens.

La card se reconoce de un vistazo: nombre, una línea y solo lo que cambia. No lleva botón "Entrar": toda la card lleva al ítem (`href`).

## Cuándo usarlo

- Ítem de un listado (curso, desafío, archivo) con título y menú.

## Alternativas

- [`generic-card`](../card/card.md): una superficie libre.
- [`generic-offer-card`](../offer-card/offer-card.md): una oferta del mercado.
- [`generic-course-card`](../course-card/course-card.md): un curso del alumno con nivel, avance y vidas.

## API

| Nombre         | Tipo                    | Default  |
| -------------- | ----------------------- | -------- |
| `title`        | `string` (requerido)    | —        |
| `subtitle`     | `string`                | `''`     |
| `color`        | `string \| null`        | `null`   |
| `cover`        | `boolean`               | `false`  |
| `muted`        | `boolean`               | `false`  |
| `headingLevel` | `2 \| 3 \| 4 \| 5 \| 6` | `3`      |
| `layout`       | `'card' \| 'row'`       | `'card'` |
| `href`         | `string \| null`        | `null`   |
| `actions`      | `GenericMenuItem[]`     | `[]`     |
| `actionsLabel` | `string`                | `''`     |
| `actionSelect` | salida: item elegido    |          |
| `opened`       | salida: `MouseEvent`    |          |

Contenido proyectado: `[detail]` (uno o más badges **o** una sola métrica, nunca los dos) y `[footer]` (una sola acción principal).

- **Proporción.** En `layout="card"` la card mantiene una proporción de 5:3 (con un alto mínimo de 11,5rem) y fija el detalle abajo, así las cards de una grilla quedan alineadas y no se aplastan en tiras anchas por ancho que sea su celda. Si el contenido necesita más lugar, la card crece en alto.
- **Badge solo si no está activa.** Una card activa va sin badge: es el estado normal. Un borrador o un ítem archivado lleva su badge en `[detail]` (puede llevar dos, por ejemplo "Borrador" y "Solo lectura"). Con `muted` el título se atenúa, pero el estado lo dice el badge, nunca solo el color.
- **Una sola métrica.** Si el ítem muestra un avance, ponelo con `<generic-progress detail label="Progreso" tone="primary" [value]="60" [showPercent]="true">`: ocupa todo el ancho del detalle. Siempre con `label` (es el nombre accesible) y el número con `showPercent`, nunca una barra sola.

- **Tapa.** Con `cover` la card dibuja arriba una tapa teñida con `color` y una banda más gruesa, como la tapa de un cuaderno: la tapa toma el alto que sobra y el título y el subtítulo quedan abajo (el título, en hasta dos líneas). Sirve para ítems sin imagen que se tienen que distinguir en una grilla por su color (las materias del alumno). Es decorativa (`aria-hidden`). Solo en `layout="card"` y con `color`: en filas o sin color no se dibuja.
- La banda (6px, 10px con tapa) lleva el color del ítem, o `--border-subtle` si no tiene. **Nunca el estado**: el estado va en un badge dentro de `[detail]`.
- Con `href` toda la card es el link y el título es su nombre accesible; el ⋮ y el pie quedan fuera del link. Con router, usá `(opened)` para `preventDefault()` y navegar, pero ignorá los clics con modificadores (`ctrlKey`, `metaKey`, `shiftKey` o `button !== 0`) para que abran en otra pestaña.
- El título es un encabezado de nivel `headingLevel` (3 por defecto); ajustalo para no saltear niveles en la página.
- El ⋮ se oculta sin `actions` y se llama "Acciones de <título>" salvo que pases `actionsLabel`. Una acción `danger` que va después de otras se separa con una línea: ponela al final (por ejemplo "Archivar").
- `layout="row"` pone las mismas partes en una línea para vistas de lista; por debajo de 36rem el detalle baja bajo el título.
- Grilla sugerida: `repeat(auto-fill, minmax(min(20rem, 100%), 1fr))` con `gap: 1rem`. Usá `auto-fill` (no `auto-fit`) para que con pocas cards las columnas no se estiren.

## Uso

```html
<!-- Activa, para un alumno: sin badge y con una métrica -->
<generic-content-card
  title="Programación III"
  subtitle="Comisión 2 · 1.er cuatrimestre 2026"
  color="#2563eb"
  href="/courses/12"
  [actions]="[{ id: 'copy', label: 'Copiar código de invitación' }]"
  (actionSelect)="run($event)"
>
  <generic-progress detail label="Progreso" tone="primary" [value]="60" [showPercent]="true" />
</generic-content-card>

<!-- Archivada: título atenuado y un badge -->
<generic-content-card
  title="Bases de Datos"
  subtitle="Comisión 1 · 2.º cuatrimestre 2025"
  color="#2563eb"
  href="/courses/7"
  [muted]="true"
>
  <generic-badge detail tone="neutral" appearance="outline">Archivada</generic-badge>
</generic-content-card>
```
