# generic-status-icon

Ícono de línea para un tono de feedback, pintado con el color de ese tono. Es la pieza que usan `generic-callout` y `generic-toast`, así ambos muestran siempre el mismo ícono. Es decorativo (`aria-hidden`): acompañalo con texto.

## Cuándo usarlo

- Para marcar un estado (info, éxito, aviso, error) junto a un texto propio, fuera de un callout o un toast.

## Alternativas

- Un aviso con texto y fondo: [`generic-callout`](../callout/callout.md).
- Un ícono cualquiera del set: [`generic-icon`](../icon/icon.md).

## API

| Nombre       | Tipo                                                        | Default   |
| ------------ | ----------------------------------------------------------- | --------- |
| `tone`       | `'neutral' \| 'info' \| 'success' \| 'warning' \| 'danger'` | requerido |
| `size`       | `number` (px)                                               | `22`      |
| `appearance` | `'line' \| 'solid'`                                         | `'line'`  |

## Uso

```html
<generic-status-icon tone="warning" [size]="18" /> Faltan 2 entregas
```

## Apariencia sólida

`appearance="solid"` rellena el círculo (o el triángulo) con el color de relleno del tono y dibuja el glifo encima en su color de contraste, por ejemplo una (i) blanca sobre un círculo lleno para un disparador de ayuda. Usa los mismos pares que los botones rellenos (`--accent-<tono>-fill` y `--on-accent-<tono>`, o `--text-primary` / `--bg-surface` para `neutral`), que cumplen AA en arcade y sober, claro y oscuro. Sigue siendo decorativo: si está dentro de un botón, el nombre accesible lo da el botón.

```html
<generic-status-icon tone="info" appearance="solid" [size]="18" />
```
