# generic-wallet

Chip de billetera: moneda pixelada, saldo y unidad. Es el indicador compacto de saldo para barras superiores y tarjetas.

## Cuándo usarlo

> Componente de dominio TPI. Ver el [catálogo](../../README.md#componentes-de-dominio-tpi).

- Chip compacto de saldo en barras y tarjetas.

## Alternativas

- [`generic-coin-counter`](../coin-counter/coin-counter.md): el saldo principal.

## API

| Nombre   | Tipo                           | Default     |
| -------- | ------------------------------ | ----------- |
| `amount` | `number \| string` (requerido) | —           |
| `unit`   | `string`                       | `'monedas'` |

El saldo se muestra tal cual: si necesitás separador de miles, pasalo ya formateado (`"1.240"`).

## Uso

```html
<generic-wallet [amount]="balance()" /> <generic-wallet amount="1.240" unit="puntos" />
```

## Additional presentation APIs (0.10.0)

`reservedAmount?: number | string` adds the reserved balance when nonzero. `availableLabel` (default: disponibles) and `reservedLabel` (default: reservadas) distinguish balances using visible text. Without reserves, the existing amount/unit presentation is preserved. Locale-formatted zero reserves (including 0,00) are hidden automatically. With reserves, both amounts retain unit as well as their available/reserved terms.
