# generic-timeline

Línea de tiempo cronológica para hitos de desafíos, registros de auditoría y trazas de ejecución. Implementa `<ol>` semántico con conectores visuales responsivos, etiquetas de fecha (`<time datetime="...">`) e indicadores con badges e íconos que garantizan contraste y accesibilidad (WCAG 1.4.1).

## Cuándo usarlo

- Línea de tiempo de evidencias y ejecuciones de desafíos prácticos.
- Historial de actividad o transiciones de estado en cursos y auditorías.

## API

| Input          | Tipo                                             | Default         | Descripción                                                                                                      |
| -------------- | ------------------------------------------------ | --------------- | ---------------------------------------------------------------------------------------------------------------- |
| `items`        | `readonly GenericTimelineItem[]` (requerido)     | —               | Eventos ordenados en la línea de tiempo.                                                                         |
| `selectable`   | `boolean`                                        | `true`          | Si es `false`, los items no son botones (sin foco ni `itemSelect`): para historiales de solo lectura.            |
| `ariaLabel`    | `string` (requerido)                             | —               | Nombre accesible para la lista ordenada de eventos.                                                              |
| `orientation`  | `'vertical' \| 'horizontal'`                     | `'vertical'`    | Disposición visual del flujo temporal.                                                                           |
| `groupBy`      | `'none' \| 'day' \| 'month' \| (item) => string` | `'none'`        | Agrupa los eventos bajo títulos (`h3`) por día, mes o función propia.                                            |
| `density`      | `'comfortable' \| 'compact'`                     | `'comfortable'` | Espaciado de las filas.                                                                                          |
| `toneIcons`    | `boolean`                                        | `false`         | Muestra un ícono por tono (check, close, alert, clock) en los items sin `icon`, para no depender solo del color. |
| `undatedLabel` | `string`                                         | `'Sin fecha'`   | Título de los items sin fecha válida al agrupar por día o mes.                                                   |
| `locale`       | `string`                                         | navegador       | Idioma de los títulos de día y mes.                                                                              |

| Output       | Tipo                  | Descripción                                      |
| ------------ | --------------------- | ------------------------------------------------ |
| `itemSelect` | `GenericTimelineItem` | Emite el evento seleccionado por clic o teclado. |

### Modelo `GenericTimelineItem`

```typescript
export interface GenericTimelineItem {
  readonly id: string;
  readonly title: string;
  readonly timestamp: string | Date;
  readonly description?: string;
  readonly tone?: Tone;
  readonly icon?: GenericIconName;
  readonly statusText?: string;
  readonly expanded?: boolean;
}
```

## Variantes

- `orientation="horizontal"`: flujo horizontal con scroll.
- `groupBy`: cada grupo es un `<li>` con un título `h3` y su propia lista ordenada, nombrada por ese título. Sin `groupBy` el marcado no cambia.
- `density="compact"`: filas más densas; el área interactiva mantiene al menos 24px de alto.
- Tonos: `tone` colorea el indicador; `statusText` muestra un badge con texto y `toneIcons` agrega un glifo, así que el estado nunca depende solo del color.

## Uso

```html
<generic-timeline
  [items]="evidenceEvents"
  ariaLabel="Evidencias del desafío"
  (itemSelect)="onSelectMilestone($event)"
/>
```
