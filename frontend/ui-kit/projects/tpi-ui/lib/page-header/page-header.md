# generic-page-header

Encabezado de una pantalla: enlace de volver, título, subtítulo, meta y acciones en un layout común. Reemplaza los encabezados escritos a mano en cada pantalla.

## Cuándo usarlo

- Una vez por pantalla, arriba del contenido.

## Alternativas

- [`generic-back-link`](../back-link/back-link.md): solo el enlace "Volver", sin título.
- [`generic-breadcrumb`](../breadcrumb/breadcrumb.md): jerarquías de más de un nivel; se proyecta en `[breadcrumb]`.

## API

| Nombre                | Tipo                                        | Default     |
| --------------------- | ------------------------------------------- | ----------- |
| `title`               | `string` (requerido)                        | —           |
| `subtitle`            | `string`                                    | —           |
| `level`               | `1 \| 2`                                    | `1`         |
| `backLink`            | `string \| UrlTree`                         | —           |
| `backLabel`           | `string`                                    | —           |
| `backQueryParams`     | `Params`                                    | —           |
| `backPrefix`          | `string`                                    | `'Back to'` |
| `width`               | `'full' \| 'narrow' \| 'default' \| 'wide'` | `'full'`    |
| `backHidden`          | `boolean`                                   | `false`     |
| `backWaiting`         | `boolean`                                   | `false`     |
| `titleHidden`         | `boolean`                                   | `false`     |
| `focusTitle`          | `boolean`                                   | `false`     |
| `titleTransitionName` | `string \| null`                            | `null`      |
| `sticky`              | `boolean`                                   | `true`      |

Slots: `[breadcrumb]` (arriba del enlace), `[meta]` (bajo el subtítulo), `[actions]` (al final de la fila del título) y `[titleAside]` (al lado del título, por ejemplo para badges de estado).

## Accesibilidad

- El enlace de volver muestra el chevron y el nombre del destino (`backLabel`). Su nombre accesible es `"<backPrefix> <backLabel>"` ("Back to Challenges"), así que el texto visible está contenido en el nombre (WCAG 2.5.3). Se muestra solo si hay `backLink` y `backLabel` (o `backWaiting`). Pasá `backPrefix` para otro idioma.
- Si `backWaiting` es `true`, el enlace se anuncia como ocupado y deshabilitado (`aria-disabled="true"` y `aria-busy="true"`), evitando navegación. Mantiene `href` (si hay `backLink`) y el foco mientras espera; la activación se bloquea en fase de captura.
- Si `backHidden` es `true`, el enlace de volver se oculta por completo.
- Un solo `h1` por pantalla incluso si `titleHidden` es `true` (oculto visualmente con clase accesible, no con `display: none`).
- Si `focusTitle` es `true`, el foco se mueve al encabezado (`generic-title`) con `tabindex="-1"` al iniciar la vista.
- La sección se nombra con `aria-labelledby` apuntando al título.
- Es sticky solo cuando la ventana mide más de `40rem` de alto (y `sticky` es `true`), para que con zoom 200 % quede espacio de lectura (WCAG 1.4.10) y no tape contenido enfocado (WCAG 2.4.11). Pasá `sticky="false"` para pantallas que llenan el viewport o controlan su propio scroll.
- Sticky, el fondo es opaco para que el contenido que scrollea no se vea detrás del título. Elegí un color con contraste de al menos 4.5:1 contra el título.
- Foco visible con el anillo del kit.

## Variables CSS

| Variable                      | Default         | Para qué                                                                                                                  |
| ----------------------------- | --------------- | ------------------------------------------------------------------------------------------------------------------------- |
| `--tpi-page-header-top`       | `0`             | Offset del encabezado sticky (por ejemplo, el alto de una barra superior).                                                |
| `--tpi-page-header-bg`        | `var(--bg-app)` | Fondo del encabezado sticky. Igualalo a la superficie sobre la que va. `generic-app-shell` lo fija a `var(--bg-surface)`. |
| `--tpi-page-header-inset-end` | `0px`           | Espacio libre a la derecha, para que las acciones no queden bajo controles que flotan en esa esquina.                     |

Un encabezado sin sticky es transparente: muestra la superficie que tiene detrás. Hasta ahora llevaba `--bg-app` también en ese caso, así que una página que lo usaba sobre otra superficie veía una franja de otro color.

`generic-app-shell` ya fija las dos últimas variables en su panel: dentro del shell no hace falta configurar nada, y las acciones del encabezado quedan fuera del cluster flotante de notificaciones y cuenta.

## Uso

```html
<generic-page-header
  title="Desafío 3"
  subtitle="Práctico"
  backLink="/challenges"
  backLabel="Desafíos"
  backPrefix="Volver a"
>
  <generic-badge meta>Activo</generic-badge>
  <generic-button actions>Editar</generic-button>
</generic-page-header>
```

## Anchos de página (`--tpi-page-width-*`)

El tema define tres tokens de ancho de contenido: `--tpi-page-width-narrow` (40rem), `--tpi-page-width-default` (64rem) y `--tpi-page-width-wide` (80rem). Usalos en vez de escribir un `max-width` fijo en cada pantalla, y sobrescribilos en `:root` o en un contenedor para ajustar la escala. `generic-page-header` los usa con el input `width`: `narrow`, `default` o `wide` limitan y centran el encabezado; `full` (por defecto) lo deja del ancho de su contenedor, como antes.

```html
<generic-page-header title="Ajustes" width="narrow" />
```

```css
.page {
  max-width: var(--tpi-page-width-default);
  margin-inline: auto;
}
```
