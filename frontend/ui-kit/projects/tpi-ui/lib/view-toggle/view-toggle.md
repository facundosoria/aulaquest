# generic-view-toggle

Alterna una lista entre vista de tarjetas y grilla. Va en todas las listas largas.

## Cuándo usarlo

- Alternar una lista entre tarjetas y grilla.

## Alternativas

- [`generic-segmented`](../segmented/segmented.md): cualquier otro modo o filtro.

## API

| Nombre | Tipo                    | Default     |
| ------ | ----------------------- | ----------- |
| `mode` | `cards \| list` (model) | `'cards'`   |
| `size` | `compact \| control`    | `'compact'` |

`size="control"` iguala la altura del toggle (38px) a la de los controles de formulario (`generic-select`, `generic-search-field`) para armar toolbars alineadas. `compact` (28px) es el tamaño de siempre y no cambia el render actual.

## Teclado

`role="radiogroup"` con dos `role="radio"` (`aria-checked`) y una sola parada de Tab, en la opción marcada. `ArrowLeft`/`ArrowUp` eligen tarjetas y `ArrowRight`/`ArrowDown` eligen grilla; el foco sigue a la selección.

## Textos y accesibilidad

Todo texto visible o leído por lectores de pantalla es configurable. Los defaults están en
español para no cambiar el render actual; una app en otro idioma debe pasar estos inputs.

| Nombre       | Tipo     | Default               |
| ------------ | -------- | --------------------- |
| `groupLabel` | `string` | `'Cómo ver la lista'` |
| `cardsLabel` | `string` | `'Cards'`             |
| `cardsTitle` | `string` | `'Ver como cards'`    |
| `listLabel`  | `string` | `'Grilla'`            |
| `listTitle`  | `string` | `'Ver como grilla'`   |

## Uso

```html
<generic-view-toggle [(mode)]="view" />
```
