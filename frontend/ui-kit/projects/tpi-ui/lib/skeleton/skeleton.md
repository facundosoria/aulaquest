# generic-skeleton

Esqueleto de carga que anticipa la forma del contenido. Respeta `prefers-reduced-motion`.

## Cuándo usarlo

- Anticipar la forma del contenido mientras carga.

## Alternativas

- [`generic-spinner`](../spinner/spinner.md): carga sin forma conocida.
- [`generic-empty-state`](../empty-state/empty-state.md): cuando no hay datos.

## API

| Nombre    | Tipo                              | Default  |
| --------- | --------------------------------- | -------- |
| `variant` | `text \| title \| avatar \| card` | `'text'` |
| `lines`   | `number`                          | `1`      |

## Uso

```html
<generic-skeleton variant="card" /> <generic-skeleton [lines]="3" />
```
