# generic-spinner

Indicador de carga. El label es solo accesible.

## Cuándo usarlo

- Indicar que algo carga sin conocer la forma ni el avance.

## Alternativas

- [`generic-skeleton`](../skeleton/skeleton.md): cuando conocés la forma.
- [`generic-progress`](../progress/progress.md): cuando conocés el avance.

## API

| Nombre  | Tipo             | Default      |
| ------- | ---------------- | ------------ |
| `size`  | `sm \| md \| lg` | `'md'`       |
| `label` | `string`         | `'Cargando'` |

## Uso

```html
<generic-spinner size="lg" label="Guardando cambios" />
```

## Movimiento reducido

Con `prefers-reduced-motion: reduce`, cada ciclo dura 3 segundos, tanto en el
indicador circular como en Arcade. El movimiento se reduce sin congelar el
indicador. Esta preferencia se aplica a todos los usos de `GenericSpinner`.
