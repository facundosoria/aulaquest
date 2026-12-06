# generic-grade-badge

Badge que muestra una calificación porcentual (0-100) y colorea el `tone` según qué tan cerca está del umbral de aprobación.

## Cuándo usarlo

> Componente de dominio TPI. Ver el [catálogo](../../README.md#componentes-de-dominio-tpi).

- Nota 0–100 coloreada según el umbral de aprobación.

## Alternativas

- [`generic-badge`](../badge/badge.md): otra etiqueta.
- [`generic-progress`](../progress/progress.md): un avance.

## API

| Nombre             | Tipo                 | Default |
| ------------------ | -------------------- | ------- |
| `score`            | `number` (requerido) | —       |
| `passingThreshold` | `number`             | `60`    |
| `size`             | `'sm' \| 'md'`       | `'md'`  |

## Lógica de tone

- `score >= passingThreshold` → `success` (aprobado).
- `score >= passingThreshold * 0.7` → `gold` (zona de riesgo, cerca de aprobar pero no llega).
- En cualquier otro caso → `danger` (reprobado, lejos del umbral).

En general, la banda `gold` es `[threshold * 0.7, threshold)`. Por ejemplo, con el `passingThreshold` por defecto de `60`, la banda `gold` cubre `[42, 60)` y todo lo menor a `42` es `danger`.

El badge no muestra una etiqueta fija: renderiza el valor numérico real, por ejemplo `{{ score() }}%`.

## Uso

```html
<generic-grade-badge [score]="85" />
<generic-grade-badge [score]="45" [passingThreshold]="70" size="sm" />
```
