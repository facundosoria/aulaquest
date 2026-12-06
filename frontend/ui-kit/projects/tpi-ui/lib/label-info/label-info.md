# generic-label-info

Botón con ícono de información que va pegado a la etiqueta de un campo y muestra una explicación corta en un tooltip. `generic-input`, `generic-select` y `generic-textarea` lo dibujan solos cuando recibís `labelInfo`; usalo directo solo para armar un campo propio.

## Cuándo usarlo

- Un campo necesita una explicación corta sin ocupar lugar (por ejemplo, el formulario de un desafío).

## Alternativas

- `hint` del campo: texto siempre visible debajo del campo.
- [`generic-tooltip`](../tooltip/tooltip.md): ayuda sobre cualquier otro elemento.

## Uso en un campo

```html
<generic-input label="Puntaje" labelInfo="Puntos que suma el desafío al completarse." required />
```

- El ícono es un botón real, fuera del `<label>`, con el nombre «Más información sobre Puntaje» (cambiá el comienzo con `labelInfoLabel`). Hacer clic en la etiqueta sigue enfocando el campo.
- El texto se muestra con hover o foco (un clic o toque enfoca el botón); `Esc` lo cierra.
- El campo dibuja una copia visualmente oculta del texto y la enlaza con `aria-describedby`, así que el lector de pantalla lo lee con el campo y no solo desde el ícono.
- El botón mide 24×24 px, el mínimo de WCAG 2.5.8.
- Sin `labelInfo` el DOM de la etiqueta no cambia: el contenedor `tpi-label-row` solo aparece con el ícono.
- Con una etiqueta larga que se parte en varias líneas, el ícono queda junto a la última palabra.
- El ícono sigue activo con el campo deshabilitado.
- No se dibuja sin `label` o con `labelHidden`.
- `generic-combobox`, checkbox, radio y file-upload no lo tienen. Para un campo propio, usá `<generic-label-info>` junto a tu etiqueta y dibujá vos la copia oculta del texto, con un `id` que agregues al `aria-describedby` del control.

## API

| Input         | Tipo     | Default                   | Descripción                              |
| ------------- | -------- | ------------------------- | ---------------------------------------- |
| `text`        | `string` | requerido                 | Explicación del tooltip.                 |
| `label`       | `string` | `''`                      | Etiqueta del campo; nombra al botón.     |
| `buttonLabel` | `string` | `'Más información sobre'` | Comienzo del nombre accesible del botón. |

En el campo: `labelInfo` (texto) y `labelInfoLabel` (comienzo del nombre accesible).
