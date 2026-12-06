# generic-data-list

Datos de una pantalla de detalle como pares etiqueta–valor, con `<dl>`: la etiqueta en `--tpi-text-secondary` y el valor en `--tpi-text`. Hasta `columns` columnas cuando hay lugar (2 por defecto, aunque el contenedor sea muy ancho) y una en celular.

Para cifras destacadas usá `generic-stat`; para estados, `generic-badge` junto al título. Esto es para datos.

## Cuándo usarlo

- Datos de un detalle como pares etiqueta–valor.
- El detalle debajo de una fila de [`generic-table`](../table/table.md): con `[columns]="4"` usa el ancho de la tabla y con `dense` acompaña su letra. Mostrá solo lo que las columnas no muestran.

## Alternativas

- [`generic-table`](../table/table.md): muchas filas comparables.

## API

| Nombre      | Tipo                                                                                            | Default |
| ----------- | ----------------------------------------------------------------------------------------------- | ------- |
| `items`     | `GenericDataItem[]`                                                                             | `[]`    |
| `emptyText` | `string`                                                                                        | `'—'`   |
| `columns`   | `number` (máximo de columnas; nunca más que los datos que hay)                                  | `2`     |
| `dense`     | `boolean` (letra más chica y etiquetas con más contraste, para el detalle de una fila de tabla) | `false` |

`GenericDataItem` es `{ label: string; value: string | number | null | undefined; key?: string; wide?: boolean }`. Con `wide: true` el par ocupa toda la fila, para textos largos como una devolución.

Para mostrar un valor con otro componente (un badge, un botón de descarga), dale un `key` al ítem y proyectá un `ng-template` con `genericDataValue` y ese mismo nombre; el ítem es el contexto (`let-item`):

```html
<generic-data-list
  dense
  [columns]="4"
  [items]="[{ label: 'Pruebas', key: 'tests', value: '12 de 12 pasan' }]"
>
  <ng-template genericDataValue="tests" let-item>
    <generic-badge tone="success">{{ item.value }}</generic-badge>
  </ng-template>
</generic-data-list>
```

Un valor vacío (`null`, `undefined` o `''`) muestra `emptyText` en gris; `0` se muestra como `0`.

Un lector de pantalla puede leer `—` como "guion" o saltearlo; si el dato vacío importa, pasá un texto explícito, por ejemplo `emptyText="Sin dato"`.

## Uso

```html
<generic-card>
  <generic-data-list
    [items]="[
      { label: 'Cohorte', value: 'MSI 2026 - C1' },
      { label: 'Modalidad', value: 'Presencial' },
      { label: 'Horario', value: 'Lun y Mié 18:00' },
      { label: 'Aula', value: null }
    ]"
  />
</generic-card>
```
