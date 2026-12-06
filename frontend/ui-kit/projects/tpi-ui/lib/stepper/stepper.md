# generic-stepper

Pasos de un flujo (alta, lección, onboarding). Los pasos `locked` no se pueden clickear.

## Cuándo usarlo

- Pasos de un flujo (alta, onboarding).

## Alternativas

- [`generic-tabs`](../tabs/tabs.md): vistas sin orden.
- [`generic-pagination`](../pagination/pagination.md): páginas de una lista.

## API

| Nombre         | Tipo                                          | Default        |
| -------------- | --------------------------------------------- | -------------- |
| `steps`        | `GenericStep[]`                               | `[]`           |
| `currentIndex` | `number`                                      | `0`            |
| `orientation`  | `'horizontal' \| 'vertical'`                  | `'horizontal'` |
| `density`      | `'default' \| 'compact'`                      | `'default'`    |
| `labels`       | `'auto' \| 'always'`                          | `'auto'`       |
| `readonly`     | `boolean`                                     | `false`        |
| `stepClick`    | output `{ step: GenericStep; index: number }` | —              |

### GenericStep

| Campo         | Tipo       | Significado                                                                    |
| ------------- | ---------- | ------------------------------------------------------------------------------ |
| `id`          | `string`   | Identificador único del paso                                                   |
| `label`       | `string`   | Título visible del paso                                                        |
| `description` | `string?`  | Línea secundaria en orientación vertical; se oculta en orientación horizontal. |
| `locked`      | `boolean?` | Si es true, el paso no se puede clickear                                       |

`density="compact"` reduce el espaciado (padding) y el tamaño de los círculos de cada paso, ideal para contenedores estrechos (por ejemplo, al lado del título de un desafío).

`labels="always"` mantiene visibles todas las etiquetas de los pasos incluso en contenedores angostos (<600px), donde por defecto (`auto`) solo se muestra la etiqueta del paso activo.

`readonly` dibuja cada paso como texto, sin botón: no hay parada de foco ni click, y `aria-current="step"` queda en el paso activo. Sirve para flujos que solo muestran dónde está la persona (en angosto sigue mostrando todas las etiquetas).

## Uso

```html
<generic-stepper
  [steps]="[
    { id: 'a', label: 'Consigna', description: 'Qué debe resolver' },
    { id: 'b', label: 'Tablas', description: 'Con qué va a trabajar' },
    { id: 'c', label: 'Corrección', description: 'Cómo se evalúa' }
  ]"
  orientation="vertical"
  [currentIndex]="0"
  (stepClick)="go($event.index)"
/>
```
