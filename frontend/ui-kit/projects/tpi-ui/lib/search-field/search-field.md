# generic-search-field

Buscador con ícono, botón para limpiar y tres tamaños.

## Cuándo usarlo

- Buscar dentro de una lista.

## Alternativas

- [`generic-input`](../input/input.md): otro texto.
- [`generic-combobox`](../combobox/combobox.md): filtrar por un valor.

## API

| Nombre        | Tipo             | Default    |
| ------------- | ---------------- | ---------- |
| `value`       | `string` (model) | `''`       |
| `placeholder` | `string`         | `'Buscar'` |
| `label`       | `string`         | `''`       |
| `showLabel`   | `boolean`        | `false`    |
| `shortcut`    | `string`         | `''`       |
| `size`        | `sm \| md \| lg` | `'md'`     |
| `disabled`    | `boolean`        | `false`    |

`showLabel` muestra `label` como texto visible arriba del campo (con `<label for>`), para alinearlo con un `generic-select` o `generic-input` que ya tienen label visible. Por defecto (`false`) el label sigue siendo solo `aria-label`. Con `showLabel` y un `label` no vacío, el nombre accesible lo da el `<label>`; sin `label` se mantiene el `aria-label` del placeholder.

`shortcut` muestra una pista de teclado (`.tpi-search-kbd`) mientras el campo está vacío; es solo visual, no registra el atajo.

## Textos y accesibilidad

Todo texto visible o leído por lectores de pantalla es configurable. Los defaults están en
español para no cambiar el render actual; una app en otro idioma debe pasar estos inputs.

| Nombre       | Tipo     | Default              |
| ------------ | -------- | -------------------- |
| `clearLabel` | `string` | `'Limpiar búsqueda'` |

## Uso

```html
<generic-search-field [(value)]="query" placeholder="Buscá por nombre o efecto" shortcut="⌘K" />
```
