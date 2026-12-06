# generic-calendar-widget

Widget de calendario mensual para el dashboard de alumnos y docentes. Muestra una grilla de 6×7 días (lunes a domingo) con el día actual resaltado y puntos de color por tipo de evento.

Qué muestra cada tamaño:

- `2x2` (por defecto): grilla mensual completa de 6×7 días con navegación mes a mes, puntos de 7px por tipo de evento y menú de opciones ⋮.
- `1x1`: versión compacta de la grilla mensual completa, con puntos reducidos para caber en una celda `1x1`.

No tiene datos propios ni llama a ningún servicio: recibe los eventos y avisa cuando el usuario cambia el mes visible. Las fechas con formato `'yyyy-mm-dd'` se interpretan como fecha local (medianoche local) y los eventos con fecha inválida se descartan en lugar de fijarse a hoy.

## Cambio de mes y carga de datos

`month` es un input de dos vías (`model`). Con `[(month)]` la app recibe el primer día (`Date`) del mes nuevo cada vez que se navega con las flechas y puede pedir los eventos correspondientes. El widget dibuja los eventos del mes visible.

## Tipos de evento

Cada evento declara un `type` (`'class' | 'close' | 'survey' | 'ai'`), que define el color del punto en la grilla y la barra lateral en el tooltip/popover. Cada día dibuja hasta 3 puntos sin repetir tipos.

| Tipo       | Etiqueta (`es`) | Etiqueta (`en`) | Etiqueta (`pt`) |
| ---------- | --------------- | --------------- | --------------- |
| `'class'`  | Clase           | Class           | Aula            |
| `'close'`  | Cierre          | Due             | Entrega         |
| `'survey'` | Encuesta        | Survey          | Pesquisa        |
| `'ai'`     | IA corrige      | AI grades       | IA corrige      |

## Tooltip y popover fijado

- **Tooltip de hover o foco:** al pasar el puntero o enfocar un día con eventos se abre un tooltip (`role="tooltip"`) con hasta `maxTooltipEvents` eventos (por defecto `4`). Si el día tiene más eventos, muestra el resumen «+N más · Seleccioná para ver todos». En las filas inferiores se abre hacia arriba para no salirse del contenedor. Presionar `Escape` descarta el tooltip sin mover el puntero ni el foco.
- **Popover fijado:** al hacer clic o activar un día con eventos se fija un popover (`role="dialog"`) con todos los eventos del día en una lista con scroll interno y foco inicial en el botón de cerrar. Se cierra con `Escape` (devolviendo el foco al botón del día), con el botón de cerrar, haciendo clic fuera del popover, volviendo a activar el mismo día, o al mover el foco con teclado fuera de la celda del día.

## Accesibilidad

- La grilla usa `role="grid"` con `aria-label` del mes visible y cada día del mes es un `<button>` con un `aria-label` descriptivo que incluye la fecha y el resumen de sus eventos; los puntos son decorativos (`aria-hidden="true"`).
- El día actual se marca con `aria-current="date"`.
- Los días con eventos exponen `aria-haspopup="dialog"` y `aria-expanded`.
- El tooltip es descartable con `Escape` (WCAG 1.4.13) y el popover fijado administra el foco y lo devuelve al botón del día al cerrarse.
- La lista del popover fijado solo agrega `tabindex="0"`, `role="region"` y `aria-label` cuando realmente desborda (`scrollHeight > clientHeight`), evitando paradas de tabulación vacías.

## Cuándo usarlo

- En la grilla bento «Mi resumen» del home de alumnos y docentes.

## Alternativas

- [`generic-date-field`](../date-field/date-field.md): elegir una fecha en un formulario.

## API

| Input              | Tipo                               | Default    | Descripción                                                                                             |
| ------------------ | ---------------------------------- | ---------- | ------------------------------------------------------------------------------------------------------- |
| `month`            | `Date \| string \| null` (`model`) | mes actual | Mes visible (`Date` o `'yyyy-mm-dd'`). Dos vías con `[(month)]`; emite `Date` al navegar con flechas.   |
| `today`            | `Date \| string \| null`           | hoy        | Fecha de referencia para resaltar el día actual y distinguir días pasados.                              |
| `locale`           | `'es' \| 'en' \| 'pt'`             | `'es'`     | Idioma de los nombres de mes, días de la semana, etiquetas de tipo y textos del popover.                |
| `events`           | `readonly GenericCalendarEvent[]`  | `[]`       | Eventos a mostrar como puntos en el mes y detallar en el tooltip o popover fijado.                      |
| `size`             | `'2x2' \| '1x1'`                   | `'2x2'`    | Tamaño del widget bento (`'1x1'` y el legacy `'mini'` renderizan compacto; cualquier otro usa `'2x2'`). |
| `loading`          | `boolean`                          | `false`    | Reemplaza el cuerpo por un esqueleto que conserva la altura del widget.                                 |
| `showMenu`         | `boolean`                          | `true`     | Muestra el botón de menú ⋮ en el encabezado.                                                            |
| `maxTooltipEvents` | `number \| string`                 | `4`        | Máximo de eventos visibles en el tooltip de hover/foco antes de resumir el resto (mínimo `1`).          |

```ts
export type GenericCalendarEventType = 'class' | 'close' | 'survey' | 'ai';
export type GenericCalendarLocale = 'es' | 'en' | 'pt';
export type GenericCalendarSize = '2x2' | '1x1';

export interface GenericCalendarEvent {
  readonly date: Date | string;
  readonly type: GenericCalendarEventType;
  readonly title: string;
  readonly detail: string;
}
```

| Output        | Tipo                     | Descripción                                        |
| ------------- | ------------------------ | -------------------------------------------------- |
| `monthChange` | `Date \| string \| null` | Cambió el mes en pantalla (del `model` `month`).   |
| `menu`        | `void`                   | Se hizo clic en el botón de menú ⋮ del encabezado. |

## Uso

```html
<generic-calendar-widget
  size="2x2"
  [(month)]="visibleMonth"
  [today]="today"
  locale="es"
  [events]="events()"
  (menu)="openWidgetMenu()"
/>
```
