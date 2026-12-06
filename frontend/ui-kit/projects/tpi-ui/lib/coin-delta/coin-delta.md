# generic-coin-delta

Variación de monedas con signo y color: verde para ingresos (`+20`), rojo para gastos (`−350`). Pensado para libros de movimientos y tablas.

## Cuándo usarlo

> Componente de dominio TPI. Ver el [catálogo](../../README.md#componentes-de-dominio-tpi).

- Ingreso o gasto de monedas en tablas y movimientos.

## Alternativas

- [`generic-coin-counter`](../coin-counter/coin-counter.md): el saldo total.

## API

| Nombre   | Tipo                 | Default     |
| -------- | -------------------- | ----------- |
| `amount` | `number` (requerido) | —           |
| `unit`   | `string`             | `'monedas'` |

El cero se muestra sin signo y en verde. El color usa `--accent-success` y `--urgent`, por lo que respeta tema y apariencia.

## Uso

```html
<generic-coin-delta [amount]="20" /> <generic-coin-delta [amount]="-350" />
```
