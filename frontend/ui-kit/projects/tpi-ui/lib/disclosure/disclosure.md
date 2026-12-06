# generic-disclosure

Sección desplegable que sigue el patrón _disclosure_ de WAI-ARIA: el título es un botón (`aria-expanded`, `aria-controls`) dentro de un encabezado y el contenido es el elemento que controla (sin rol `region`, para no llenar la lista de landmarks cuando hay una sección por unidad). Cerrada muestra un resumen debajo del título (al lado, con `density="compact"`); el contador queda siempre a la derecha, junto a la flecha. Con `icon`, una baldosa con el color de acento identifica la sección. En arcade, cerrada, la tarjeta se levanta al pasar el mouse (borde iluminado y sombra dura, como los ítems del riel); abierta, el borde queda resaltado y el contenido entra con una animación corta.

## Cuándo usarlo

- Sección que se abre y se cierra.
- Secciones apiladas dentro de una página (unidades de un curso, secciones de un formulario): usá `flush` y armá el contenido con [`generic-list-item`](../list-item/list-item.md).

## Alternativas

- [`generic-tabs`](../tabs/tabs.md): vistas alternativas.
- [`generic-course-outline`](../course-outline/course-outline.md): módulos de un curso.

## API

| Nombre             | Tipo                                                                                                                          | Default         |
| ------------------ | ----------------------------------------------------------------------------------------------------------------------------- | --------------- |
| `title`            | `string` (requerido)                                                                                                          | —               |
| `icon`             | `GenericIconName \| null` (baldosa de acento antes del título)                                                                | `null`          |
| `flush`            | `boolean` (sin tarjeta: solo un divisor abajo, para apilar secciones en una página)                                           | `false`         |
| `order`            | `number \| undefined` (posición visible como chip numérico antes del título)                                                  | `undefined`     |
| `summary`          | `string`                                                                                                                      | `''`            |
| `count`            | `number \| undefined`                                                                                                         | `undefined`     |
| `fill`             | `boolean` (estira la sección al alto de su celda de grid/flex o al espacio libre de una columna flex)                         | `false`         |
| `density`          | `'comfortable' \| 'compact'` (`compact`: cabecera de una línea, menos padding, título más chico y resumen al lado del título) | `'comfortable'` |
| `appearance`       | `'default' \| 'section'` (`section`: flecha al inicio, tarjeta neutral cerrada y acentuada abierta con barra izquierda)       | `'default'`     |
| `open`             | `boolean` (model)                                                                                                             | `false`         |
| `chevron`          | `'start' \| 'end'` (`start`: la flecha va antes del chip de orden)                                                            | `'end'`         |
| `previewLines`     | `number` (líneas visibles con la sección cerrada; `0` oculta todo)                                                            | `0`             |
| `previewMoreLabel` | `string` (texto del botón de vista previa, cerrada)                                                                           | `'Ver más'`     |
| `previewLessLabel` | `string` (texto del botón de vista previa, abierta)                                                                           | `'Ver menos'`   |

Además: `accent` (`string | null`, default `null`), `accentHeader` (`boolean`, default `false`), `ariaKeyshortcuts` (`string | null`, default `null`), `collapsible` (`boolean`, default `true`) e `initiallyOpen` (`boolean | undefined`, sin valor predeterminado).

`collapsible="false"` deja la sección siempre expandida: el título pasa a ser texto dentro del encabezado (sin botón, sin `aria-expanded`/`aria-controls`, sin chevron ni resumen), así nada anuncia una acción imposible. `open` se conserva: al volver a `collapsible`, la sección recupera el estado que tenía. `initiallyOpen` define únicamente el estado inicial de una sección no controlada; omitido, la sección empieza cerrada, con `true` empieza abierta y con `false` cerrada. Un valor inicial enlazado a `open` tiene prioridad, y luego `open`/`openChange` siguen siendo la fuente de verdad.

```html
<generic-disclosure
  title="Unidad 1"
  [accent]="section.color"
  [collapsible]="section.collapsible"
  [initiallyOpen]="section.initiallyOpen"
/>
```

`ariaKeyshortcuts` se aplica al botón del título, que es el elemento enfocable, para anunciar un atajo que implementa el consumidor (por ejemplo `Alt+ArrowUp Alt+ArrowDown` para reordenar). El componente no escucha esas teclas.

`fill` estira el host y su sección interna hasta el alto de la celda de grid o flex donde está (`align-self: stretch`), para que la última sección de una columna termine alineada con la columna vecina sin `::ng-deep`. Sin `fill` mide lo que mide su contenido. Como última hija de una columna flex (`flex-direction: column`) también crece para ocupar el espacio libre (`flex: 1 1 auto` con `min-height: 0`).

## Uso

```html
<generic-disclosure
  title="Programación IV"
  summary="6 desafíos · 5 publicados"
  [count]="6"
  [(open)]="open"
>
  <generic-table ... />
</generic-disclosure>
```

## Flecha al inicio

`chevron="start"` pone la flecha antes del chip de orden (flecha · número · título), para secciones largas donde se lee primero la izquierda. Solo cambia el orden visual: la flecha es decorativa y el botón del título, sus `aria-expanded` y `aria-controls`, y los slots quedan igual. El slot `disclosureLead` sigue primero. En todas las variantes, pasar el mouse por la zona del título (no por los slots) tiñe la fila con `--bg-surface-alt`.

## Acento

`accent` recibe un color CSS ya resuelto (un hex o `var(--category-N)`) y lo aplica a una barra lateral del encabezado (visible aunque no haya orden ni ícono), al chip de orden y a la baldosa del ícono. La barra no ocupa espacio y no reemplaza colores semánticos. Con `accentHeader`, además tiñe la fila del encabezado con un degradé suave; el cuerpo no cambia. La intensidad la define el kit según el tema (el claro lleva el doble que el oscuro). Las mezclas tienen un porcentaje acotado, y dentro del encabezado teñido el texto apagado pasa a `--text-primary`, así el contraste no depende del color elegido. El color nunca es la única señal: el título y el número llevan el significado.

```html
<generic-disclosure flush title="Unidad 1" [order]="1" accent="var(--category-2)" accentHeader>
  ...
</generic-disclosure>
```

## Vista previa

`previewLines` deja ver las primeras N líneas del contenido con la sección cerrada (recorte por alto de línea del texto del cuerpo). Debajo aparece un botón con `aria-expanded` y `aria-controls`, **solo cuando el contenido no entra** en esas líneas (se mide con `ResizeObserver`); abierta, el botón queda para volver a cerrarla (también se mide abierta: una sección que arranca abierta con contenido corto no lo muestra). Los controles que quedan debajo del recorte (enlaces, botones, campos) se vuelven `inert` mientras está cerrada, así Tab no cae en algo que no se ve; el texto visible sigue accesible. Con vista previa el contenido cerrado no usa `hidden="until-found"`, porque ya está a la vista.

```html
<generic-disclosure
  title="Enunciado"
  [previewLines]="3"
  previewMoreLabel="Ver enunciado completo"
  [(open)]="open"
>
  <p>{{ statement }}</p>
</generic-disclosure>
```

## Density

`density="compact"` turns the header into one tight line for dense places (a bar over a scene, under a page header): less padding, a smaller title and the closed summary beside the title instead of under it. It combines with `flush`, and a default disclosure projected inside a compact one is not affected.

- **Truncation:** the summary is the first to give way. A long title or summary ends in an ellipsis and keeps its full text in the native `title`; the button's accessible name (the title) and its description (the summary, only while closed) do not change.
- **Narrow headers and zoom:** the title keeps a readable minimum width, and badges and statistics wrap before it collapses, so nothing overlaps the count, the actions or the chevron.
- **Title typography:** `titleVariant="heading"` keeps its display font at the inherited size; the default title uses the small heading size in arcade.
- **Long titles:** outside `compact`, a word with no spaces breaks inside the title (`overflow-wrap: anywhere`) instead of overlapping the badges and the chevron. `compact` keeps one line with an ellipsis.

```html
<generic-disclosure title="Unit 1" summary="6 challenges" density="compact" [(open)]="open">
  <generic-badge disclosureBadges tone="success">Published</generic-badge>
  <generic-table ... />
</generic-disclosure>
```

## Apariencia de sección

`appearance="section"` mueve la flecha al inicio, alinea los slots de estado y acciones a la derecha y dibuja una franja plana con la flecha sin recuadro (Figma `587:3964`) y resalta la tarjeta abierta con borde al 50 % de `--accent-primary`, encabezado suavemente teñido con `--accent-primary` y barra izquierda de 4 px (conserva `--text-primary` y `--focus-ring-color` en contraste AA y usa `Highlight` en modo de alto contraste). Combina con `density="compact"`.

```html
<generic-disclosure appearance="section" title="Unidad 1" summary="6 desafíos" [(open)]="open">
  <span disclosureStats>5 / 6</span>
  <generic-table ... />
</generic-disclosure>
```

## Header slots

El encabezado acepta contenido proyectado por atributo, siempre **al lado** del botón del título y nunca dentro de él; lo demás sigue siendo el contenido expandido:

| Atributo            | Posición                                                    |
| ------------------- | ----------------------------------------------------------- |
| `disclosureLead`    | Antes del orden y del título (p. ej. el agarre de arrastre) |
| `disclosureBadges`  | Junto al título (badges de estado)                          |
| `disclosureStats`   | Después de los badges (estadísticas de resumen)             |
| `disclosureActions` | Al final, antes de la flecha (menú de acciones)             |

```html
<generic-disclosure title="Unidad 1" [order]="1" [count]="6" [(open)]="open">
  <button disclosureLead type="button" aria-label="Reordenar unidad 1">…</button>
  <generic-badge disclosureBadges tone="success">Publicada</generic-badge>
  <span disclosureStats>6 desafíos · 5 publicados</span>
  <generic-dropdown disclosureActions iconOnly label="Acciones de la unidad 1" [items]="menu" />
  <generic-table ... />
</generic-disclosure>
```

- Un slot vacío no ocupa espacio. El título sigue siendo el único contenido del `<h2>`: los badges y las estadísticas quedan fuera del encabezado.
- Los controles que proyectes (botones, enlaces, el trigger de `generic-dropdown`, badges interactivos) conservan su propio click y teclado y **no** abren ni cierran la sección. Lo proyectado en un slot (también un asa de arrastre o el disparador de un tooltip, que no son enfocables) recibe sus propios eventos de puntero, así que tocar el texto de las estadísticas tampoco alterna. El resto del encabezado sí, porque el botón del título se estira sobre toda la fila. Como son hermanos del botón y no hijos, los lectores de pantalla los exponen como controles independientes. El menú del dropdown se dibuja en un overlay.
- **Cambio de comportamiento:** el encabezado ya no es un `<summary>` dentro de un `<details>`. El valor, los inputs y los slots son los mismos; cambia el DOM (`button[aria-expanded]` dentro de `h2` y el contenido como elemento controlado). El contenido cerrado usa `hidden="until-found"`, así que la búsqueda de la página (Ctrl+F) lo abre cuando coincide, en los navegadores que lo soportan; en los demás queda oculto hasta abrirlo.
- Cada control interactivo necesita su propio nombre accesible que diga de qué sección es. El arrastre y su alternativa por teclado son responsabilidad del consumidor.
- Los números (orden, estadísticas) usan cifras tabulares.
