# generic-select

Select estilizado, nativo por defecto. Para menús de acciones usá `generic-dropdown`.

## Cuándo usarlo

- Elegir un valor de una lista en un formulario.

## Alternativas

- [`generic-combobox`](../combobox/combobox.md): un filtro compacto.
- [`generic-dropdown`](../dropdown/dropdown.md): un menú de acciones.

## API

| Nombre           | Tipo                     | Default                         |
| ---------------- | ------------------------ | ------------------------------- |
| `label`          | `string`                 | `''`                            |
| `ariaLabel`      | `string`                 | `''`                            |
| `placeholder`    | `string`                 | `''`                            |
| `hint`           | `string`                 | `''`                            |
| `labelInfo`      | `string`                 | `''`                            |
| `labelInfoLabel` | `string`                 | `'Más información sobre'`       |
| `error`          | `string`                 | `''`                            |
| `required`       | `boolean`                | `false`                         |
| `emptyLabel`     | `string`                 | `'No hay opciones disponibles'` |
| `disabled`       | `boolean`                | `false`                         |
| `options`        | `GenericSelectOption[]`  | `[]`                            |
| `groups`         | `GenericSelectGroup[]`   | `[]`                            |
| `value`          | `string` (model)         | `''`                            |
| `variant`        | `'native' \| 'listbox'`  | `'native'`                      |
| `menuWidth`      | `'trigger' \| 'content'` | `'trigger'`                     |
| `inline`         | `boolean`                | `false`                         |
| `labelHidden`    | `boolean`                | `false`                         |
| `size`           | `'md' \| 'lg'`           | `'md'`                          |
| `chars`          | `number \| undefined`    | `undefined`                     |

`groups` renderiza `<optgroup>` nativos y, si no está vacío, reemplaza a `options`. Usá
`ariaLabel` solo cuando no haya `label` visible.

La variante `native` mantiene el `<select>` del navegador y es la opción recomendada para
listas de texto. Para mostrar contenido adicional dentro de cada opción, usá `variant="listbox"`:

```ts
const courses: GenericSelectOption[] = [
  {
    value: 'math',
    label: 'Matemática',
    badge: { label: '3', ariaLabel: '3 mensajes sin leer', tone: 'danger' },
  },
  { value: 'history', label: 'Historia', marker: '★' },
];
```

```html
<generic-select label="Curso" variant="listbox" [options]="courses" [(value)]="courseId" />
```

`badge` acepta `label`, `tone` opcional, `appearance` opcional (`'soft' | 'outline' | 'solid'`) y `ariaLabel` opcional. `marker` es un texto inicial
opcional. El valor cerrado muestra solo el nombre seleccionado; el menú incluye el badge en el
nombre accesible de la opción y marca la seleccionada con un check. Las flechas, Home/End y la
búsqueda por letras mueven la opción activa; Enter/Espacio selecciona y Escape cierra sin cambiar
el valor. Las opciones deshabilitadas se omiten. `groups` también funciona en esta variante.

La opción `placeholder` también aparece en el listbox y permite volver a `value=""`. Los valores
son claves únicas y estables, también entre grupos; cambiar el orden conserva la opción activa.
Si se elimina o deshabilita la opción activa, se activa la primera habilitada sin cambiar `value`.
Si no quedan opciones habilitadas, no se expone `aria-activedescendant`. Deshabilitar el control o
cambiar a `native` cierra el panel. Perder foco o presionar fuera del componente también lo cierra.
La opción activa se desplaza a la vista después del render. Los grupos exponen su nombre accesible.

## Aspecto del listbox

Con `variant="listbox"` el control y su menú se pueden estilar con variables CSS, sin `::ng-deep`.
Se definen en el `<generic-select>` (con una clase) o en un ancestro. Sin ellas el aspecto no cambia:
cada valor por defecto es el que el control ya tenía.

| Variable                              | Qué cambia                                      | Por defecto                   |
| ------------------------------------- | ----------------------------------------------- | ----------------------------- |
| `--tpi-select-trigger-bg`             | Relleno del control cerrado                     | `var(--control-bg)`           |
| `--tpi-select-trigger-font-size`      | Tamaño del texto del control                    | `var(--fs-ui)`                |
| `--tpi-select-trigger-font-weight`    | Peso del texto del control                      | `400`                         |
| `--tpi-menu-surface`                  | Fondo del menú (el mismo del panel del popover) | `var(--bg-app)`               |
| `--tpi-select-menu-radius`            | Esquinas del menú                               | `var(--radius-control)`       |
| `--tpi-select-menu-padding`           | Aire interno del menú                           | `4px`                         |
| `--tpi-select-menu-gap`               | Espacio entre opciones                          | `0`                           |
| `--tpi-select-menu-shadow`            | Sombra del menú                                 | `0 8px 24px rgb(0 0 0 / 12%)` |
| `--tpi-select-option-padding`         | Relleno de cada opción                          | `6px 10px`                    |
| `--tpi-select-option-font-size`       | Tamaño del texto de las opciones                | `inherit`                     |
| `--tpi-select-option-selected-bg`     | Tinte de la opción elegida                      | `transparent`                 |
| `--tpi-select-option-selected-weight` | Peso del texto de la opción elegida             | `400`                         |
| `--tpi-select-check-color`            | Color del check de la opción elegida            | `inherit`                     |

```css
.orden {
  --tpi-select-trigger-bg: var(--tpi-surface);
  --tpi-select-trigger-font-size: var(--fs-small);
  --tpi-select-trigger-font-weight: 600;
  --tpi-menu-surface: #fff;
  --tpi-select-menu-radius: 12px;
  --tpi-select-menu-padding: 8px;
  --tpi-select-menu-gap: 4px;
  --tpi-select-option-padding: 12px;
  --tpi-select-option-font-size: var(--fs-ui);
  --tpi-select-option-selected-weight: 600;
  --tpi-select-option-selected-bg: color-mix(in srgb, var(--accent-primary-fill) 10%, transparent);
  --tpi-select-check-color: var(--accent-primary-text);
}
```

```html
<generic-select
  class="orden"
  label="Ordenar por"
  variant="listbox"
  menuWidth="content"
  [options]="orden"
/>
```

El borde del control sigue siendo el del kit (`--border-control`): un borde más suave que ese no llega
a los 3:1 de contraste que WCAG 1.4.11 pide para el borde de un control. `--tpi-menu-surface` no
cambia con el tema: si el fondo es fijo, ponelo también para el tema oscuro, igual que en el panel del
filtro. En `size="lg"` y en `inline` el control conserva su propio tamaño de texto.

Con `menuWidth="content"` el menú mide lo que pide su opción más larga, nunca menos que el control, con
un tope de 60 caracteres o el 90 % de la ventana, así ninguna opción se parte en dos. Si así se saldría
por la derecha de la ventana y entra del lado izquierdo, se alinea con el borde derecho del control, y
se vuelve a medir si la ventana cambia de tamaño con el menú abierto. Un select `inline` siempre tiene
este menú. Sin `menuWidth` el menú mide lo mismo que el control. La opción elegida sigue marcada con
`aria-selected` y el check es decorativo: el nombre accesible no cambia.

Con `groups`, `--tpi-select-menu-gap` separa también las opciones de cada grupo y el nombre del grupo de
su primera opción.

## Uso

```html
<generic-select label="Curso" placeholder="Elegí uno" [options]="courses" [(value)]="courseId" />
```

## En línea

`inline`, `labelHidden` y `chars` funcionan igual que en
[`generic-input`](../input/input.md#en-línea), con las dos variantes. El select va sobre una línea
de texto o de código, con la fuente de alrededor y un alto compacto. El hint y el error se ocultan
a la vista pero siguen describiendo el control, así que la pantalla tiene que mostrar el error en
otro lado.

Sin `chars`, un select en línea toma el ancho de su opción más larga (o del placeholder), así que
no cambia de tamaño al elegir. En `listbox`, el panel crece hasta su opción más larga (60
caracteres como máximo) aunque el disparador sea angosto.

`chars` acepta el atributo sin corchetes (`chars="8"`); un valor vacío o no numérico se ignora. Si
el texto elegido no entra en `chars`, se corta con puntos suspensivos.

El panel del `listbox` en línea es `position: absolute` dentro del campo, así que un contenedor que
recorta (como `.tpi-code-block pre`, que tiene `overflow` propio) lo corta o le agrega scroll. En
un fragmento de código usá la variante `native`, o dejá el `listbox` fuera de contenedores con
`overflow`.

```html
<pre><code><generic-select inline labelHidden label="Blanco 3" [options]="streams" [(value)]="stream" />.println(total);</code></pre>
```

## Form-field scale (`size`)

`size="lg"` is for screens where the select sits in the same row as larger native fields: the label uses the body size at weight 700, and the control is 44px high with body-size text and 14px side padding (it overrides the shared `--control-*` tokens on the controls). `md` keeps today's 38px control. `inline` still wins over `size`.

The hint/error row is always a mounted polite live region, so an error that appears later is announced. While it is empty it takes no room (`.tpi-messages:empty` cancels its gap), so a field that never shows a message does not reserve space. A `hint` or an `error` keeps `aria-describedby`/`aria-invalid`.

The label stays tied to the control, `role="combobox"` on the listbox trigger, keyboard and focus ring are unchanged. This replaces restyling `.tpi-field`, `.tpi-control` and `.tpi-messages` from a consumer with `::ng-deep`.

```html
<generic-select label="Country" size="lg" [options]="countries" [(value)]="country" />
```

## Información junto a la etiqueta

Con `labelInfo` aparece un ícono de información pegado a la etiqueta; su texto se muestra en un tooltip y queda enlazado al control con `aria-describedby`. `hint` sigue siendo el texto fijo debajo del campo. Detalles en [`generic-label-info`](../label-info/label-info.md).

```html
<generic-select label="Puntaje" labelInfo="Puntos que suma el desafío." />
```
