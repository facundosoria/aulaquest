# generic-list-item

Una fila de lista: ícono opcional, título, una línea de datos en gris y contenido a la derecha (un badge, una fecha o una acción). Con `link` (ruta de la app, sin recargar la página) o `href` (URL común) la fila es un link, con `clickable` es un botón y, sin ninguno de los dos, es texto. El contenido de la derecha queda **afuera** del link o del botón, así puede tener sus propios controles.

Poné las filas dentro de un elemento con `role="list"`; entre filas seguidas aparece un divisor.

## Cuándo usarlo

- Listas de cosas que se abren o se descargan: archivos, recursos, entregas, notificaciones, intentos.
- Dentro de una sección plegable (`generic-disclosure`), para armar secciones con su contenido.

## Alternativas

- [`generic-table`](../table/table.md): muchas filas con columnas para comparar, ordenar o filtrar.
- [`generic-data-list`](../data-list/data-list.md): pares etiqueta–valor de un solo registro.
- [`generic-content-card`](../content-card/content-card.md): ítems visuales en grilla.

## API

| Nombre          | Tipo                      | Default      |
| --------------- | ------------------------- | ------------ |
| `title`         | `string` (requerido)      | —            |
| `meta`          | `string`                  | `''`         |
| `icon`          | `GenericIconName \| null` | `null`       |
| `iconRendering` | `'adaptive' \| 'line'`    | `'adaptive'` |
| `link`          | `string \| unknown[]`     | —            |
| `href`          | `string \| null`          | `null`       |
| `clickable`     | `boolean`                 | `false`      |
| `active`        | `boolean`                 | `false`      |
| `current`       | `'page' \| 'true'`        | `'page'`     |
| `selected`      | `boolean \| null`         | `null`       |
| `titleLines`    | `1 \| 2 \| null`          | `null`       |
| `ariaLabel`     | `string \| null`          | `null`       |
| `itemClick`     | output `void`             | —            |

`titleLines` limita el título a 1 o 2 líneas con puntos suspensivos. Corta en los espacios y dentro de una palabra solo si esa palabra no entra, así un título largo nunca ensancha la columna. El recorte es solo visual: el nombre accesible sigue siendo el título completo. La fila muestra el título completo como `title` siempre que `titleLines` esté definido, aunque el texto entre sin recortarse.

`active` marca la fila actual: pone `aria-current` en el link o botón (nunca en el host), una barra de acento y el título más grueso. En una fila de solo texto no tiene efecto. El valor es `page` por defecto, pensado para las filas de una lista de navegación; con `current="true"` la fila es el ítem actual dentro de la página (por ejemplo el archivo abierto de una lista de archivos) y el lector no lo anuncia como una página.

`ariaLabel` pone el nombre accesible (`aria-label`) en el control de la fila: el link, el botón o el radio. Reemplaza al nombre calculado desde el título, así que incluí el título en el texto. En una fila de texto plano no tiene efecto. El método público `focus(options?)` enfoca ese mismo control (no hace nada en una fila de texto plano), para no consultar el DOM interno del kit.

`iconRendering` define cómo se dibuja `icon`. En la apariencia sobria los íconos decorativos (como `scroll` o `trophy`) se ocultan; con `iconRendering="line"` se dibuja el contorno monocromo y la fila conserva su ícono. Con `adaptive` (por defecto) sigue la apariencia, igual que `generic-icon`.

`selected` convierte la fila en una opción de una elección única: la fila pasa a `role="radio"` con `aria-checked` (`true` o `false`) y el host deja de ser `listitem`. Solo aplica a filas `clickable`: una fila con `link`/`href` o de texto plano solo muestra la barra de acento, sin semántica de radio. Con `true` lleva la misma barra de acento y el título grueso que `active`. Sin definirlo (`null`) la fila es una fila de lista normal. Las filas van en un contenedor con la directiva `genericRadioList` (ver abajo) en lugar de `role="list"`, y tienen que ser `clickable`: el estado lo manejás vos con `itemClick`.

Slot `[leading]` (o `[icon]`): reemplaza al ícono del kit cuando necesitás proyectar otro elemento al inicio de la fila (por ejemplo un `<generic-avatar leading ...>`), un ícono propio o una imagen. Si tiene contenido, gana sobre el input `icon` (son mutuamente excluyentes).

Accesibilidad: el contenido de `[leading]` queda dentro del `<a>` o `<button>` de la fila, así que su texto alternativo (el `alt` de una imagen, las iniciales de un avatar) se suma al nombre accesible del control y el lector lo anuncia antes del título. Si el título ya identifica a la persona, proyectá contenido decorativo (`alt=""` o `aria-hidden="true"`). Tampoco pongas elementos interactivos: no se pueden anidar dentro del botón o enlace.

Slot `[trailing]`: contenido a la derecha de la fila. En una fila con `link`, `href` o `clickable`, el link o el botón cubre toda la fila: el hover, el foco y el click incluyen el contenido pasivo de `[trailing]` (un badge, un contador, una fecha). Los controles que proyectes ahí (un botón, un link, un menú) quedan por encima y mantienen su propio comportamiento.

Accesibilidad: el contenido de `[trailing]` no forma parte del nombre accesible del link o botón. Si un badge aporta información (por ejemplo, "2 reportes pendientes"), repetila en `meta` o en el título.

## Elección única: `genericRadioList`

Directiva para el contenedor de filas con `[selected]`. Le pone `role="radiogroup"` y resuelve el teclado del patrón WAI-ARIA: un solo tab stop (la fila elegida o, si no hay, la primera), flechas para pasar a la fila siguiente o anterior (con vuelta al extremo) y elegirla, y Home/End para ir a la primera o a la última. Las flechas dentro del contenido `[trailing]` no se interceptan. La directiva no guarda el valor: lo mantenés vos y actualizás `[selected]` desde `(itemClick)`. Dale al contenedor un `aria-label` o `aria-labelledby`.

```html
<div genericRadioList aria-label="Tipo de pregunta">
  @for (type of types; track type.id) {
  <generic-list-item
    [title]="type.name"
    [meta]="type.description"
    [icon]="type.icon"
    clickable
    [selected]="picked() === type.id"
    (itemClick)="picked.set(type.id)"
  />
  }
</div>
```

## Uso

```html
<div role="list">
  <generic-list-item title="Apunte de la unidad" meta="PDF · 2,1 MB" icon="pdf" [href]="fileUrl" />
  <generic-list-item
    title="Entrega"
    meta="Cierra el 2/9 a las 22:30"
    icon="upload"
    clickable
    (itemClick)="open()"
  >
    <generic-badge trailing tone="gold">Pendiente</generic-badge>
  </generic-list-item>
</div>
```
