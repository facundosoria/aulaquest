# generic-insignia-icon

Arte pixel (8×8) de las insignias, igual al catálogo de insignias del mock. Se tiñe con un solo color: el contorno y el brillo salen de ese color, y el detalle dorado es fijo.

**No confundir con `generic-item-icon`**: ese es el set de ítems del mercado (escudos, vidas, potenciadores, monedas). Este es solo para insignias / logros.

## Cuándo usarlo

> Componente de dominio TPI. Ver el [catálogo](../../README.md#componentes-de-dominio-tpi).

- Arte pixel de una insignia.

## Alternativas

- [`generic-icon`](../icon/icon.md): íconos de interfaz.

## API

| Nombre  | Tipo                                                                        | Default                        |
| ------- | --------------------------------------------------------------------------- | ------------------------------ |
| `kind`  | `shield \| target \| heart \| trophy \| up \| crown \| flag \| bolt` (req.) | —                              |
| `color` | `string` (cualquier color CSS o `var(...)`)                                 | `'var(--accent-primary-fill)'` |
| `size`  | `number` (px)                                                               | `56`                           |
| `label` | `string` (vacío = decorativo)                                               | `''`                           |

`INSIGNIA_KINDS` exporta la lista de artes, útil para un selector de ícono.

## Uso

```html
<generic-insignia-icon kind="shield" />
<generic-insignia-icon kind="trophy" color="#b87333" label="Hito de XP · Bronce" />
<generic-insignia-icon kind="crown" color="var(--accent-gold-fill)" [size]="40" />
```
