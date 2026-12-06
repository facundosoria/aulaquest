# generic-data-diff

Visualizador estructurado de diferencias (Before / After) para registros de auditoría, mutaciones de parámetros y comparaciones de entidades. Cumple estrictamente con WCAG 1.4.1 (no utiliza color como único medio de distinción, incorporando badges con texto explícito "Modificado", "Agregado", "Eliminado").

## Cuándo usarlo

- Auditorías de backoffice / logs de cambios antes y después.
- Historial de parámetros en desafíos o cursos.
- Comparación de versiones o snapshots de configuración.

## API

| Input             | Tipo                             | Default   | Descripción                                                             |
| ----------------- | -------------------------------- | --------- | ----------------------------------------------------------------------- |
| `before`          | `unknown`                        | `null`    | Estado previo. Si es `null`/`undefined`, es creación.                   |
| `after`           | `unknown` (requerido)            | —         | Estado actual/posterior. Si es `null`, es eliminación.                  |
| `caption`         | `string` (requerido)             | —         | Título / caption accesible de la tabla de comparación.                  |
| `fieldLabels`     | `Record<string, string>`         | `{}`      | Diccionario para traducir claves a nombres legibles.                    |
| `labels`          | `Partial<GenericDataDiffLabels>` | `{}`      | Textos de títulos, badges y marcadores. Por defecto, español.           |
| `mode`            | `'table' \| 'split' \| 'inline'` | `'table'` | Modo de presentación visual.                                            |
| `onlyDifferences` | `boolean`                        | `false`   | Si es `true`, oculta los campos sin cambios.                            |
| `kind`            | `'data' \| 'text' \| 'rows'`     | `'data'`  | Qué se compara: objetos/escalares, dos textos o dos conjuntos de filas. |
| `rowKey`          | `string`                         | índice    | `kind="rows"`: columna que identifica cada fila.                        |
| `context`         | `number`                         | `3`       | `kind="text"` con `onlyDifferences`: líneas de contexto.                |

## Visor unificado

`kind="text"` compara dos textos línea por línea (con `diffLines`) y los muestra en una tabla con número de línea: una columna (`mode` `table` o `inline`) o dos columnas lado a lado (`mode="split"`). Cada línea agregada o eliminada lleva un signo `+`/`-` y un texto oculto para lectores de pantalla ("Agregado"/"Eliminado"), así que el color nunca es la única señal. Si no hay diferencias se anuncia "Sin cambios".

`kind="rows"` recibe en `before`/`after` arrays de registros, los empareja por `rowKey` (con `diffRows`) y muestra una fila por registro agregado/eliminado o por celda modificada, con los mismos modos `table`, `split` e `inline` que `kind="data"`.

```html
<generic-data-diff
  kind="text"
  mode="split"
  caption="Cambios en la consigna"
  [before]="oldText"
  [after]="newText"
/>
<generic-data-diff
  kind="rows"
  rowKey="id"
  caption="Resultado SQL"
  [before]="oldRows"
  [after]="newRows"
/>
```

## Uso

```html
<generic-data-diff
  [before]="previousConfig"
  [after]="currentConfig"
  [fieldLabels]="{ initialLives: 'Vidas iniciales', maxLives: 'Vidas máximas' }"
  caption="Cambios en la configuración del nivel"
/>
```

Con `onlyDifferences` en `kind="text"`, cada tramo de líneas sin cambios omitido se reemplaza por una fila separadora visible ("Se omiten N línea(s) sin cambios", configurable con `labels.hiddenLines`, donde `{count}` es la cantidad). Un `kind="rows"` sin `before` ni `after` (carga) no muestra el aviso de registro nuevo.
