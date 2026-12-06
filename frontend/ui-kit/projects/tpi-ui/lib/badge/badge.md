# generic-badge

Chip de estado con fondo suave según el tono, o solo borde (`outline`) para estados neutros. El texto (y un ícono opcional) entra por proyección.

## Cuándo usarlo

- Etiqueta corta de estado o categoría ("Activo", "Borrador").
- Indicadores de novedades pendientes o no leídos (`dot` o burbujas con `corner`).

## Alternativas

- [`generic-callout`](../callout/callout.md): un aviso con texto largo.
- [`generic-status-icon`](../status-icon/status-icon.md): solo el ícono de estado.

## API

| Nombre        | Tipo                                                           | Default     |
| ------------- | -------------------------------------------------------------- | ----------- |
| `tone`        | `primary \| secondary \| gold \| success \| danger \| neutral` | `'primary'` |
| `category`    | `1 \| 2 \| 3 \| 4 \| 5 \| 6 \| 7 \| 8 \| null \| undefined`    | `null`      |
| `appearance`  | `'soft' \| 'outline' \| 'solid'`                               | `'soft'`    |
| `size`        | `'sm' \| 'md'`                                                 | `'md'`      |
| `icon`        | `GenericIconName \| null`                                      | `null`      |
| `dot`         | `boolean`                                                      | `false`     |
| `corner`      | `boolean`                                                      | `false`     |
| `ariaLabel`   | `string`                                                       | `''`        |
| `explanation` | `string`                                                       | `''`        |
| `interactive` | `boolean`                                                      | `false`     |

## Uso

```html
<generic-badge tone="success">Activo</generic-badge>
<generic-badge tone="neutral" appearance="outline">Borrador</generic-badge>
<generic-badge tone="danger"><generic-icon name="alert" [size]="14" />Vencido</generic-badge>
<generic-badge tone="danger" appearance="solid" size="sm">3</generic-badge>

<!-- Indicador de punto no leído en la esquina de un botón con ícono -->
<div class="relative">
  <generic-icon-button icon="bell" ariaLabel="Notificaciones" />
  <generic-badge tone="danger" [dot]="true" [corner]="true" ariaLabel="Notificaciones sin leer" />
</div>

<!-- Burbuja de conteo en la esquina de un avatar -->
<div class="relative">
  <generic-avatar name="Juan Pérez" />
  <generic-badge
    tone="danger"
    appearance="solid"
    size="sm"
    [corner]="true"
    ariaLabel="3 mensajes no leídos"
    >3</generic-badge
  >
</div>
```

`solid` usa el par de relleno y texto `--accent-<tone>-fill` / `--on-accent-<tone>` y números
tabulares para contadores. El tono `neutral` usa `--text-primary` / `--bg-surface`. En opciones de
`GenericSelect` con `variant="listbox"`, `badge.appearance` acepta los mismos valores.

**Cambio de comportamiento:** versiones anteriores aceptaban `solid` como alias de `soft`.
Ahora `solid` produce un relleno sólido real; quien necesite el aspecto anterior debe usar `soft`.

## Categorías (`category`)

`category` tiñe el badge con `--category-N` ([colores por categoría](../styles/categories.md)). El matiz base de `--category-N` es el mismo en arcade y Fabio, en claro y oscuro; `soft` lo mezcla con `--text-primary` y `--bg-surface`, así que su resultado cambia con el tema. Funciona con `soft`, `outline`, `solid` y `dot`. Gana sobre `tone`, y `customColor` gana sobre `category`. Un valor fuera de 1 a 8 se ignora y queda el `tone`. El color identifica, pero la etiqueta tiene que nombrar la categoría. Para un gris usá `tone="neutral"`: ninguna categoría es gris.

```html
<generic-badge tone="neutral">Común</generic-badge>
<generic-badge [category]="1">Rara</generic-badge>
<generic-badge [category]="5">Épica</generic-badge>
<generic-badge [category]="6">Legendaria</generic-badge>
```

## Icon (`icon`)

`icon` renderiza un `generic-icon` inicial antes del texto proyectado, así que no hace falta proyectar uno a mano. El ícono es decorativo (`aria-hidden`) junto al texto. Para un badge solo con ícono, definí `ariaLabel`: el badge expone entonces `role="img"` con ese nombre. `icon` se ignora en modo `dot`.

```html
<generic-badge tone="danger" icon="alert">Vencido</generic-badge>
<generic-badge tone="success" icon="check" ariaLabel="Aprobado" />
```

## Dot y esquina (`dot` y `corner`)

- `dot`: renderiza un indicador circular de 8px con el tono semántico correspondiente sin proyectar texto interior. Para accesibilidad (WCAG 2.2 AA), requiere `ariaLabel` para describir el estado ("Sin leer", "Novedades pendientes"). Si `ariaLabel` está vacío, el punto se marca automáticamente con `aria-hidden="true"`.
- `corner`: aplica posicionamiento absoluto (`top: -0.25rem; right: -0.25rem; pointer-events: none`) respecto al ancestro posicionado más cercano (`position: relative`).

## Additional presentation APIs (0.10.0)

`explanation` defaults to empty. A nonempty explanation renders a native type=button trigger with the badge content as its accessible name and the existing GenericTooltip. Keyboard focus reveals the description; Escape dismisses it. Do not project other interactive elements into an explanatory badge.

## Interactive trigger

`interactive` renders the badge as a native `type="button"` with no tooltip of its own, and `ariaLabel` names it. It is the focusable, badge-height (not 32px) activator for a rich `generic-tooltip`; see [tooltip.md](../tooltip/tooltip.md#rich-content). `explanation` takes precedence over `interactive`.

## Límites conocidos

Con `role="img"` el contenido proyectado deja de exponerse como texto para los lectores de pantalla: solo se anuncia el nombre accesible (`ariaLabel`). Si el badge lleva texto proyectado que debe leerse, no uses `role="img"` y dejá que el texto sea el nombre.
