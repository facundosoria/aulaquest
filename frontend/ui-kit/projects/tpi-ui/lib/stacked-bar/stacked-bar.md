# generic-stacked-bar

Barra horizontal segmentada para mostrar múltiples evaluaciones o categorías acumuladas sobre un total, con soporte para umbral (`marker`), estados por segmento (`done`, `pending`, `failed`) y paleta categórica.

## Cuándo usarlo

- Resumen visual de evaluaciones o puntajes compuestos (ej. revisión de intentos en `/attempts/:id/review`).
- Desglose acumulado de partes que suman a un puntaje máximo.
- Visualización de metas o umbrales de aprobación sobre una barra de progreso multicolor.

## Alternativas

- [`generic-progress`](../progress/progress.md): para indicar un único valor de progreso continuo o por pasos uniformes.
- [`generic-xp-bar`](../xp-bar/xp-bar.md): barra de experiencia hacia el siguiente nivel.
- [`generic-chart`](../chart/chart.md): gráficos estadísticos completos (dona, barras, líneas).

## API

| Nombre         | Tipo                         | Default |
| -------------- | ---------------------------- | ------- |
| `segments`     | `StackedBarSegment[]`        | `[]`    |
| `max`          | `number`                     | `100`   |
| `marker`       | `StackedBarMarker \| null`   | `null`  |
| `ariaLabel`    | `string`                     | `''`    |
| `segmentClick` | output `string` (segment id) | —       |

### Estructura de `StackedBarSegment`

```ts
interface StackedBarSegment {
  id: string;
  label: string;
  value: number;
  tone?: string;
  colorIndex?: number;
  state?: 'done' | 'pending' | 'failed';
}
```

- `state`:
  - `'done'`: segmento sólido.
  - `'pending'`: rayado diagonal suave para indicar evaluación en proceso o pendiente.
  - `'failed'`: rayado diagonal con borde de peligro (`--urgent`) para indicar que no alcanzó el mínimo requerido.
- `colorIndex`: número del 1 al 8 asignado a la paleta categórica (`--category-1` a `--category-8`).

### Estructura de `StackedBarMarker`

```ts
interface StackedBarMarker {
  value: number;
  label: string;
}
```

## Accesibilidad

- Contenedor con `role="img"`.
- `aria-label` compuesto automáticamente describiendo cada segmento, su valor, su estado y el umbral si existe (o personalizable con `ariaLabel`).
- Cumple WCAG 1.4.1 (no depender únicamente del color, ya que los segmentos tienen estados visuales rayados, bordes y etiquetas descriptivas).
- Respeta `prefers-reduced-motion`.

## Uso

```html
<generic-stacked-bar
  [segments]="[
    { id: 'tests', label: 'Tests', value: 40, state: 'done' },
    { id: 'patterns', label: 'Patterns', value: 22.5, state: 'done' },
    { id: 'coverage', label: 'Coverage', value: 15, state: 'pending' },
    { id: 'style', label: 'Style', value: 10, state: 'failed' }
  ]"
  [max]="100"
  [marker]="{ value: 60, label: 'Para aprobar: más de 60' }"
  (segmentClick)="onSelectSegment($event)"
/>
```
