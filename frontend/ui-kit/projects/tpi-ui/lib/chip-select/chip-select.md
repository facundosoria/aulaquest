# generic-chip-select

Select compacto con forma de píldora. Muestra el valor actual (con ícono opcional) y abre la lista
al hacer clic. Para un campo de formulario completo usá `generic-select`.

## Cuándo usarlo

- Elegir un valor dentro de una fila densa, como el encabezado de una tarjeta, sin agrandarlo.

## Alternativas

- [`generic-select`](../select/select.md): el campo completo de formulario, con label, hint y error.
- [`generic-dropdown`](../dropdown/dropdown.md): un menú de acciones.

## API

| Nombre        | Tipo                        | Default                         |
| ------------- | --------------------------- | ------------------------------- |
| `options`     | `GenericChipSelectOption[]` | `[]`                            |
| `ariaLabel`   | `string` (requerido)        | -                               |
| `disabled`    | `boolean`                   | `false`                         |
| `size`        | `'sm' \| 'md'`              | `'sm'`                          |
| `placeholder` | `string`                    | `''`                            |
| `emptyText`   | `string`                    | `'No hay opciones disponibles'` |
| `tone`        | `Tone \| undefined`         | `undefined`                     |
| `value`       | `string` (model)            | `''`                            |

Cada opción es `{ value, label, icon?, disabled? }`; `icon` es un `GenericIconName` que se ve en la
píldora y en la lista. `placeholder` se muestra cuando `value` no coincide con ninguna opción.
`tone` tiñe la píldora con los tokens del kit (`primary`, `secondary`, `success`, `gold`, `danger`).

## Uso

```html
<generic-chip-select ariaLabel="Bioma" [options]="biomes" [(value)]="biome" />
```

## Accesibilidad y teclado

El disparador es un `role="combobox"` con `aria-expanded` y `aria-activedescendant`; la lista es un
`role="listbox"` con opciones `role="option"` (`aria-selected`, `aria-disabled`). Flechas, Home/End y
la búsqueda por letras mueven la opción activa; Enter/Espacio abre o selecciona; Escape cierra sin
cambiar el valor. Las opciones deshabilitadas se omiten. Perder el foco o presionar fuera del
componente cierra la lista.

## Posicionamiento

La lista usa `position: fixed` calculada desde el disparador, así que un contenedor con `overflow`
(como una fila de encabezado) no la recorta. Si no entra debajo del disparador se abre hacia arriba (cuando hay más lugar ahí) y se ajusta horizontalmente al viewport. Si un ancestro tiene `transform`, `filter`, `perspective`, `contain` o `will-change`, ese ancestro pasa a ser el bloque contenedor de los elementos `fixed`; el componente lo detecta y calcula la posición relativa a él (límite conocido: el ajuste al viewport usa coordenadas de la ventana, así que dentro de un ancestro así puede quedar parcialmente fuera si el ancestro es más chico que la ventana). Se cierra al hacer scroll o redimensionar la ventana.
