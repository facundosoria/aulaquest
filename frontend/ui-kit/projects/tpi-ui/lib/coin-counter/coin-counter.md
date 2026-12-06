# generic-coin-counter

Saldo de monedas con la moneda pixel del set de ítems, como el chip de saldo del mock. En Fabio suma la palabra "monedas".

El host expone `role="status"` y `aria-label="Monedas: {count}"` para que lectores de pantalla anuncien el valor.

## Cuándo usarlo

> Componente de dominio TPI. Ver el [catálogo](../../README.md#componentes-de-dominio-tpi).

- Saldo principal de monedas del alumno.

## Alternativas

- [`generic-wallet`](../wallet/wallet.md): el chip compacto.
- [`generic-coin-delta`](../coin-delta/coin-delta.md): un movimiento +/−.

## API

| Nombre                | Tipo                 | Default |
| --------------------- | -------------------- | ------- |
| `count`               | `number` (requerido) | —       |
| `size`                | `sm \| md \| lg`     | `'md'`  |
| `animated`            | `boolean`            | `false` |
| `animationDurationMs` | `number`             | `600`   |

## Animación de conteo y reducción de movimiento

Cuando `animated` es `true`, los cambios en `count` se animan progresivamente (_count-up_ / _count-down_) mediante `requestAnimationFrame` con una curva de desaceleración (_ease-out_). La duración se configura con `animationDurationMs` (por defecto `600` ms). Por defecto `animated` es `false` para mantener el comportamiento actual de visualización inmediata.

El componente contempla accesibilidad y reducción de movimiento:

- Si el usuario tiene activo `prefers-reduced-motion: reduce` en el sistema o el atributo `data-a11y-motion="reduce"` en el documento, la animación se omite por completo y el valor final se muestra de inmediato.
- El nombre accesible (`aria-label`) del componente siempre expone el saldo final objetivo en todo momento, evitando que lectores de pantalla anuncien cifras intermedias. El número visual animado se marca como `aria-hidden="true"` mientras la animación está habilitada.

## Textos y accesibilidad

Todo texto visible o leído por lectores de pantalla es configurable. Los defaults están en
español para no cambiar el render actual; una app en otro idioma debe pasar estos inputs.

| Nombre       | Tipo     | Default      |
| ------------ | -------- | ------------ |
| `coinsLabel` | `string` | `'Monedas:'` |
| `unitLabel`  | `string` | `'monedas'`  |
| `locale`     | `string` | `'es-AR'`    |

## Uso

```html
<generic-coin-counter [count]="1250" /> <generic-coin-counter [count]="40" size="sm" />
```
