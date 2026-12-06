# generic-table

Tabla genérica con búsqueda, filtros por columna, orden y paginación. Las celdas muestran el valor de `row[column.key]` como texto.

La columna de acciones se renderiza solo cuando hay al menos una action visible; cada action puede llevar `hidden: true` para no renderizarse. Por defecto (`actionsMode="buttons"`) cada action es un botón con su `icon` opcional. Con `actionsMode="menu"` se agrupan en un menú ⋮ por fila (`generic-dropdown` con `iconOnly`), que muestra solo los labels; su nombre accesible es `actionsHeader` más el valor de la columna `actionsLabelKey` : "Acciones: Ana Torres". Sin `actionsLabelKey` usa la posición ("Acciones de la fila 3"), así que en modo menú conviene pasarlo. En los dos modos, la acción emite `actionClick` y no dispara `rowClick`.

> **Cambio de contrato en `page`:** `page` es ahora **base 0** (igual que `generic-pagination`); antes la señal pública era base 1. Si tenías `[(page)]` o `page` fijo en `1` para la primera página, pasá `0`. `go(n)` y `currentPage()` siguen siendo base 1 (solo visualización).

Las columnas con `sortable: true` muestran ↕ tenue; la columna ordenada muestra ↑ (ascendente) o ↓ (descendente) en el color de acento, y expone `aria-sort`.

## Cuándo usarlo

- Muchas filas comparables con búsqueda, filtros y orden.

Hay una sola tabla; según la tarea se usa en uno de estos modos. No armes una tabla nueva.

| La tarea es…                                   | Modo                                                                          |
| ---------------------------------------------- | ----------------------------------------------------------------------------- |
| Escanear, comparar columnas, ordenar y filtrar | Tabla simple                                                                  |
| Ver 1 o 2 datos extra sin irse                 | Fila expandible (`genericTableRowDetail`)                                     |
| Editar un registro                             | Ocultá la tabla y mostrá [`generic-edit-view`](../edit-view/edit-view.md)     |
| Un detalle que no entra sin scroll en un panel | Link a una página propia con [`generic-back-link`](../back-link/back-link.md) |
| Lo visual importa más que comparar             | Cards con [`generic-view-toggle`](../view-toggle/view-toggle.md)              |

Con `compact`, una columna con `priority: 'secondary'` se oculta y quedan las que identifican la fila (nombre, estado). La búsqueda y los filtros siguen cubriendo todas las columnas.

## Alternativas

- [`generic-data-list`](../data-list/data-list.md): datos de un solo registro.
- [`generic-content-card`](../content-card/content-card.md): listados visuales.

## API

| Nombre                       | Tipo                                                                                                                                                                               | Default                          |
| ---------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------- |
| `columns`                    | `GenericTableColumn[]`                                                                                                                                                             | `[]`                             |
| `rows`                       | `GenericTableRow[]`                                                                                                                                                                | `[]`                             |
| `searchable`                 | `boolean`                                                                                                                                                                          | `true`                           |
| `searchPlaceholder`          | `string`                                                                                                                                                                           | `'Buscar...'`                    |
| `pageSize`                   | model `number` (`[(pageSize)]`, lo cambia el selector de filas por página)                                                                                                         | `10`                             |
| `emptyMessage`               | `string`                                                                                                                                                                           | `'Sin resultados'`               |
| `striped`                    | `boolean`                                                                                                                                                                          | `false`                          |
| `actionsHeader`              | `string`                                                                                                                                                                           | `'Acciones'`                     |
| `actions`                    | `GenericTableAction[]`                                                                                                                                                             | `[]`                             |
| `actionsMode`                | `'buttons' \| 'menu'`                                                                                                                                                              | `'buttons'`                      |
| `actionsLabelKey`            | `string` (columna que nombra la fila en el menú ⋮)                                                                                                                                 | `''` (posición)                  |
| `rowClick`                   | output `GenericTableRow`                                                                                                                                                           | —                                |
| `sortChange`                 | output `{ key: string; direction: 'asc' \| 'desc' }`                                                                                                                               | —                                |
| `manualSort`                 | `boolean` (no reordena nunca las filas recibidas; orden server-side)                                                                                                               | `false`                          |
| `sortKey`                    | model `string` (`[(sortKey)]`, columna que el encabezado muestra ordenada)                                                                                                         | `''`                             |
| `sortDir`                    | model `'asc' \| 'desc'` (`[(sortDir)]`)                                                                                                                                            | `'asc'`                          |
| `actionClick`                | output `{ row: GenericTableRow; action: GenericTableAction }`                                                                                                                      | —                                |
| `caption`                    | `string` (nombre accesible, `<caption>` oculto)                                                                                                                                    | `''`                             |
| `rowKey`                     | `string` (key de la columna que identifica la fila)                                                                                                                                | `''`                             |
| `expandedRowKeys`            | model `string[]` (`[(expandedRowKeys)]`)                                                                                                                                           | `[]`                             |
| `rowExpandable`              | `((row: GenericTableRow) => boolean) \| null`                                                                                                                                      | `null`                           |
| `expandLabel`                | `string`                                                                                                                                                                           | `'Mostrar detalle'`              |
| `collapseLabel`              | `string`                                                                                                                                                                           | `'Ocultar detalle'`              |
| `expandHeader`               | `string` (encabezado oculto de la columna del toggle)                                                                                                                              | `'Detalle'`                      |
| `selectedRowKey`             | `string \| null` (fila cuyo detalle está abierto, se marca con `aria-current`)                                                                                                     | `null`                           |
| `selectable`                 | `boolean` (muestra la columna inicial de casillas de selección por fila y en el encabezado)                                                                                        | `false`                          |
| `selectedRowKeys`            | model `string[]` (`[(selectedRowKeys)]`, claves de las filas seleccionadas)                                                                                                        | `[]`                             |
| `selectionDisabled`          | `((row: GenericTableRow) => boolean) \| null` (deshabilita la casilla para ciertas filas)                                                                                          | `null`                           |
| `selectAllLabel`             | `string` (nombre accesible de la casilla del encabezado)                                                                                                                           | `'Seleccionar todas las filas'`  |
| `selectRowLabel`             | `((row: GenericTableRow) => string) \| null` (nombre accesible personalizado por fila)                                                                                             | `null`                           |
| `selectionChange`            | output `string[]` (emite las claves seleccionadas al marcar/desmarcar una fila o todas)                                                                                            | —                                |
| `compact`                    | `boolean` (solo columnas principales, sin columna de acciones)                                                                                                                     | `false`                          |
| `singleExpand`               | `boolean` (una sola fila abierta: abrir otra cierra la anterior)                                                                                                                   | `false`                          |
| `expandOnRowClick`           | `boolean` (abrir con click o Enter/Espacio en la fila; Esc cierra)                                                                                                                 | `false`                          |
| `expandToggle`               | `boolean` (con `false`, sin flecha: el detalle se abre solo desde `expandedRowKeys`, p. ej. una acción del menú)                                                                   | `true`                           |
| `emptyCell`                  | `string` (texto gris en celdas sin valor)                                                                                                                                          | `'—'`                            |
| `maxHeight`                  | `string` (alto máximo CSS, p. ej. `60vh`: el cuerpo scrollea dentro de su caja)                                                                                                    | `''`                             |
| `rowTone`                    | `(row) => 'primary' \| 'secondary' \| 'gold' \| 'success' \| 'danger' \| 'neutral' \| null` (resalta la fila; `'neutral'` = `null`)                                                | `null`                           |
| `separatorRow`               | `(row) => boolean` (filas que se dibujan como separador de ancho completo; necesita `genericTableSeparator`)                                                                       | `null`                           |
| `separatorAsRowGroup`        | `boolean` (cada separador abre su propio `<tbody>` con un `th scope="rowgroup"`)                                                                                                   | `false`                          |
| `total`                      | `number \| undefined` (con valor, paginación externa: `rows` ya es la página actual)                                                                                               | `undefined`                      |
| `pageSizeOptions`            | `number[]` (opciones del selector de filas por página del paginador; vacío lo oculta)                                                                                              | `[]`                             |
| `allowCustomPageSize`        | `boolean` (deprecado: `false` quita "Otro…" del selector de filas por página; ver `generic-pagination`)                                                                            | `true`                           |
| `minPageSize`                | `number` (mínimo del tamaño escrito)                                                                                                                                               | `1`                              |
| `maxPageSize`                | `number` (máximo del tamaño escrito; usá el tope del backend)                                                                                                                      | `100`                            |
| `customPageSizeLabel`        | `string` (nombre accesible del campo numérico)                                                                                                                                     | `'Cantidad por página'`          |
| `customPageSizeInvalidLabel` | `string` (mensaje si el valor no es entero o está fuera de rango; vacío usa uno neutro)                                                                                            | `''`                             |
| `page`                       | model `number` (página actual, **base 0** como `generic-pagination`; `[(page)]`)                                                                                                   | `0`                              |
| `rangeLabel`                 | `(range: { from, to, total }) => string` (anuncio oculto del rango; `from`/`to` base 1)                                                                                            | `Mostrando x–y de N filas`       |
| `paginationLabels`           | `Partial<{ noun, showingLabel, ofLabel, pageSizeLabel, navLabel, previousLabel, nextLabel, pageLabel }>` (textos del paginador integrado, como los inputs de `generic-pagination`) | `{}` (español, `noun` = `filas`) |
| `rowToneLabels`              | `Partial<Record<tone, string>>` (texto oculto que anuncia la fila resaltada)                                                                                                       | `{}`                             |
| `stickyHeader`               | `boolean` (fija el encabezado al scrollear; requiere `maxHeight`)                                                                                                                  | `false`                          |
| `scrollLabel`                | `string` (nombre de la caja scrolleable si no hay `caption`)                                                                                                                       | `'Tabla desplazable'`            |

### `GenericTableColumn`

| Campo        | Tipo                            | Descripción                                                         |
| ------------ | ------------------------------- | ------------------------------------------------------------------- |
| `key`        | `string`                        | Propiedad de la fila que muestra la columna                         |
| `header`     | `string`                        | Encabezado visible                                                  |
| `sortable`   | `boolean`                       | Habilita el orden ascendente/descendente                            |
| `filterable` | `boolean`                       | Muestra un filtro por valores distintos en la barra superior        |
| `align`      | `'left' \| 'center' \| 'right'` | Alineación de la celda y del encabezado                             |
| `width`      | `string`                        | Ancho CSS de la columna (p. ej. `'80px'`)                           |
| `minWidth`   | `string`                        | Ancho mínimo CSS (recomendado para columnas fijas, p. ej. `'8rem'`) |
| `sticky`     | `'start' \| 'end'`              | Fija la columna al borde izquierdo (`start`) o derecho (`end`)      |
| `priority`   | `'primary' \| 'secondary'`      | Con `compact`, las columnas `secondary` se ocultan                  |
| `help`       | `string`                        | Texto de ayuda en tooltip sobre botón (i) en el encabezado          |
| `dot`        | `(row) => string \| null`       | Color CSS del punto identificador al inicio de la celda             |

## Scroll interno y columnas fijas

`maxHeight` limita el alto de la tabla y hace que el cuerpo scrollee dentro de su propia caja; con `stickyHeader` el encabezado queda fijo. La caja es una región enfocable por teclado (`tabindex="0"`, `role="region"`) con nombre tomado de `caption` (o `scrollLabel`), para que el teclado pueda scrollearla. Sin `maxHeight` nada de esto se aplica y la tabla es la de siempre.

`rowTone` recibe una función que devuelve el tono de cada fila (o `null`): sirve para marcar las filas que difieren de lo esperado. Usa los tokens `--accent-<tono>-fill` y convive con `striped`, el hover, `sticky` y la fila seleccionada (esta última gana). El color nunca es la única señal: la fila lleva además una barra a la izquierda y un texto visualmente oculto al inicio de su primera celda ("Correcta: ", "Advertencia: ", "Con error: ", "Destacada: "), que podés cambiar con `rowToneLabels`. El texto del marcador es solo para lectores de pantalla: quien ve la tabla distingue los tonos por el color y la barra, lo que alcanza para este caso de uso.

```html
<generic-table
  [columns]="columns"
  [rows]="rows"
  [rowTone]="differs"
  [rowToneLabels]="{ danger: 'Difiere del esperado' }"
/>
```

`rowTone` también acepta el literal `'neutral'`: se trata igual que `null` (fila común, sin clase, barra ni marcador). Sirve para funciones que devuelven un tono para cada fila sin tener que distinguir "sin tono".

## Filas separadoras

Para una línea de ancho completo entre filas (por ejemplo un corte "P90" en un ranking o un salto de puestos), pasá `separatorRow` y proyectá un `ng-template` con `genericTableSeparator` (la fila llega como `let-row`). Cada fila que `separatorRow` acepta se dibuja como un único `<td colspan>` que abarca todas las columnas visibles, así el texto se anuncia una sola vez y no se repite por columna.

Los separadores son filas de paso, no datos:

- No cuentan para `pageSize`, ni para el total de páginas ni para el rango "Mostrando x de y".
- Quedan en su posición relativa a las filas de datos. Un separador se muestra en la página de la fila de datos que lo sigue; los del final, en la última página.
- Solo se ven en el orden natural: mientras hay orden activo en el cliente, búsqueda o filtros se ocultan, porque su posición deja de tener sentido. Con `manualSort` se mantienen: las filas se dibujan tal como llegan.
- Sin el template proyectado, `separatorRow` se ignora y las filas se muestran como datos.

Cuando el separador es una cabecera de grupo (por ejemplo, premios agrupados por rareza), activá `separatorAsRowGroup`: cada separador se dibuja como `<th scope="rowgroup">` dentro de su propio `<tbody>`, seguido de las filas del grupo, y el lector de pantalla anuncia el grupo junto con cada celda. Lo demás no cambia (no cuenta en `pageSize`, se oculta con orden, búsqueda o filtros). Las filas antes del primer separador forman un grupo sin cabecera, y un separador sin filas debajo (por ejemplo, dos seguidos) dibuja un `<tbody>` con solo su cabecera. Un grupo que sigue en la página siguiente repite la cabecera de su separador. El rayado (`striped`) no cuenta las cabeceras, así que todos los grupos arrancan igual; sin `separatorAsRowGroup` el rayado no cambia.

Con paginación externa (`total`) la tabla solo tiene la página actual, así que **no puede saber** a qué grupo pertenece su primera fila: si un grupo continúa desde la página anterior, incluí su separador al comienzo de `rows`.

```html
<generic-table [columns]="columns" [rows]="ranking" [separatorRow]="isCutoff" [rowTone]="tone">
  <ng-template genericTableSeparator let-row>{{ row.label }}</ng-template>
</generic-table>
```

## Paginación externa

Con `total` definido la tabla no pagina por su cuenta: `rows` ya es la página actual (la tabla no la recorta) y la cantidad de páginas es `ceil(total / pageSize)`. Sin `total` todo funciona como siempre (paginación en el cliente).

- `[(page)]` es **base 0**, igual que `generic-pagination`. Al cambiar de página emite el nuevo valor: cargá esas filas y pasalas en `rows`. Internamente `go(n)` sigue siendo base 1.
- En modo externo se desactivan el recorte de `page` al rango y el salto de página de una fila abierta desde `expandedRowKeys` (la tabla no tiene las demás páginas). Un `page` fuera de rango no se reescribe; solo se muestra recortado.
- Buscar o filtrar sigue operando sobre las filas cargadas, y además vuelve a `page = 0` (se emite el cambio para que recargues).
- Con `pageSizeOptions` el paginador muestra el selector de filas por página (se oculta sin filas, junto con el paginador): elegir un tamaño emite `pageSizeChange` y vuelve a `page = 0`. Con `[(pageSize)]` y `[(page)]` pedí `page` y `size` al backend.
- Accesibilidad: el rango ("Mostrando 11–20 de 95 filas") se anuncia en una región `aria-live="polite"` oculta, y tras un cambio de página el foco pasa a la tabla (`tabindex="-1"`), cuyo nombre es el `caption`. Pasá siempre `caption`.

```html
<generic-table
  caption="Ranking"
  [columns]="columns"
  [rows]="pageRows()"
  [pageSizeOptions]="[10, 20, 50]"
  [(pageSize)]="pageSize"
  [total]="total()"
  [(page)]="page"
/>
```

Cada columna admite `sticky: 'start' | 'end'` y `minWidth` (las columnas fijas necesitan `width` o `minWidth`). La tabla mide los anchos del encabezado y apila las columnas fijas contra su borde. La columna de ▸ (detalle) se fija al inicio cuando alguna columna se fija al inicio, y la de acciones al final cuando alguna se fija al final, así el borde fijo queda contiguo sin depender de `:first-child` / `:last-child`.

Las celdas fijas son opacas (el fondo de la fila — cebra, hover, selección, detalle abierto — se pinta sobre el color de superficie con `--row-tint`) y se apilan en este orden: celdas del cuerpo < celdas fijas < encabezado < esquinas fijas del encabezado. Con columnas fijas la tabla usa `border-collapse: separate` para que los bordes no se pierdan al scrollear. No cambian los roles de la tabla.

```html
<generic-table
  caption="Historial de asistencia"
  maxHeight="60vh"
  stickyHeader
  [columns]="[
    { key: 'alumno', header: 'Alumno', sticky: 'start', minWidth: '12rem' },
    { key: 'total', header: 'Total', sticky: 'end', minWidth: '6rem' },
  ]"
  [rows]="rows"
/>
```

## Orden manual (server-side)

Con `manualSort` la tabla nunca reordena las filas que recibe (tampoco con paginación externa). Clic en un encabezado ordenable solo actualiza `sortKey`/`sortDir` y emite `sortChange`; el consumidor pide las filas ordenadas y las pasa en `rows`. `sortKey` y `sortDir` son two-way: también pueden fijarse desde afuera para mostrar un orden aplicado en otro lado. El `th` conserva `aria-sort`, el botón sigue operable con teclado. El encabezado no se vuelve a renderizar cuando cambian las filas. Recargá desde `sortChange`, no desde `sortKeyChange`/`sortDirChange`: cada modelo emite por separado (primero la clave, después la dirección), así que uno solo ve un par inconsistente. Con paginación externa, el clic en un encabezado no reinicia `page`: reiniciala vos en el handler de `sortChange`.

```html
<generic-table
  manualSort
  [columns]="columns"
  [rows]="rows()"
  [(sortKey)]="sortKey"
  [(sortDir)]="sortDir"
  (sortChange)="reload($event)"
/>
```

## Filas expandibles

Para mostrar un detalle de ancho completo debajo de cada fila, pasá `rowKey` y proyectá un `ng-template` con `genericTableRowDetail`. Sin `rowKey` o sin template la tabla se comporta exactamente igual que antes.

- Cada fila expandible muestra un `<button>` real en una primera columna, con `aria-expanded` y `aria-controls` apuntando al detalle (ids únicos por instancia). Funciona con Enter y Espacio.
- El estado sigue al `rowKey`, así que se mantiene al ordenar, filtrar y paginar. Los valores de `rowKey` tienen que ser únicos; las filas sin valor (`null` o `''`, por ejemplo borradores) se muestran pero no se expanden.
- `[(expandedRowKeys)]` permite controlarlo desde afuera, por ejemplo para abrir una fila desde un deep link. Sin binding, la tabla lo maneja sola.
- `rowExpandable` decide qué filas tienen toggle.
- El toggle y las acciones no disparan `rowClick`, y las acciones no expanden la fila.
- Si se elimina el control enfocado porque se colapsa un detalle, se filtra, se pagina o cambia la fila, el foco vuelve al toggle de esa fila; si la fila desaparece, pasa a la tabla. Esto cubre controles que el propio componente elimina al actualizar sus filas o expansión; los cambios internos de un template proyectado deben conservar el foco por cuenta del consumidor.
- Las filas que se eliminan de `rows` se llevan su key de `expandedRowKeys`, así que si vuelven aparecen colapsadas. Un `rows` vacío se toma como "cargando" y no borra nada; por eso una recarga que deja temporalmente `rows=[]` conserva la expansión.
- En tablas `striped`, las filas de detalle no cuentan para el rayado, así que abrir una no lo invierte.
- Los estados del contenido (cargando, error, vacío) van dentro del template del detalle.

```html
<generic-table
  [columns]="columns"
  [rows]="challenges"
  rowKey="id"
  caption="Desafíos del catálogo"
  [(expandedRowKeys)]="openChallenges"
  [rowExpandable]="hasSources"
>
  <ng-template genericTableRowDetail let-row>
    <app-challenge-sources [challengeId]="row.id" />
  </ng-template>
</generic-table>
```

```ts
readonly openChallenges = signal<string[]>([]);
// Deep link: abre la fila del desafío de la URL, si viene el parámetro.
const desafio = route.snapshot.queryParamMap.get('desafio');
this.openChallenges.set(desafio ? [desafio] : []);
```

Si una key agregada desde afuera corresponde a una fila de otra página, la tabla salta a esa página. Si los datos todavía no llegaron, salta cuando la fila aparece. Si la fila existe pero la búsqueda o los filtros la ocultan, o `rowExpandable` la rechaza, no salta, ni en ese momento ni más tarde. Expandir con el toggle nunca cambia de página ni cancela un deep link pendiente.

### Ver detalle desde el menú ⋮

Con `[expandToggle]="false"` no hay flecha ni click en la fila: el detalle se abre y se cierra solo desde afuera, enlazando `[(expandedRowKeys)]`. Es el modo del demo de entregas: la acción "Ver detalles" del menú ⋮ pone o saca la key de la fila (con `singleExpand`, de a una). La fila abierta queda resaltada. Como no hay flecha, el detalle trae su propio botón ✕ ("Ocultar detalle", el texto de `collapseLabel`) arriba a la derecha; Esc dentro del detalle también lo cierra, y el foco vuelve al menú ⋮ de la fila.

Ojo con `compact`: quita la columna de acciones, así que `compact` + `[expandToggle]="false"` sin `expandOnRowClick` deja la tabla sin ningún control que abra el detalle. Con `compact`, sumá `expandOnRowClick`.

### Ver detalle con un click

Con `singleExpand` y `expandOnRowClick`, la tabla se usa como una lista de registros: un click en cualquier parte de la fila (o Enter/Espacio con la fila enfocada) abre su detalle debajo y cierra el que estaba abierto; otro click la cierra, y Esc también. La fila abierta queda resaltada. En este modo no hay columna de flecha: la fila es el control y lleva `aria-expanded`.

Para que el click no moleste: no abre ni cierra si termina una selección de texto dentro de la fila (así se puede copiar un nombre o una fecha) ni con Ctrl, Cmd o Shift apretado, y si el detalle queda fuera de la vista se desplaza lo justo para mostrarlo. `rowClick` se sigue emitiendo, así que **en este modo la app no tiene que navegar en `rowClick`**: el click de la fila es para ver el detalle; para ir a otra pantalla usá una acción del menú ⋮. Los botones y links dentro de la fila siguen funcionando como siempre, y el menú ⋮ no abre el detalle.

## Selección de filas y acciones en lote

Con `selectable` la tabla agrega una primera columna con casillas de verificación (`<input type="checkbox">`) en cada fila y una casilla general en el encabezado para seleccionar o deseleccionar todas las filas habilitadas de la página actual.

- Requiere `rowKey`: la posición en `rows` no identifica una fila entre páginas ni cuando cambian los datos, así que sin `rowKey` las casillas quedan deshabilitadas.
- Las claves seleccionadas se enlazan con `[(selectedRowKeys)]` y cada cambio emite `selectionChange`.
- La casilla del encabezado pasa automáticamente a estado `indeterminate` cuando solo algunas filas seleccionables están marcadas.
- `selectionDisabled` permite deshabilitar la selección en filas específicas.
- Hacer clic o usar Espacio/Enter sobre una casilla no dispara `rowClick` ni abre el detalle de la fila.
- Los cambios en la cantidad de filas seleccionadas se anuncian mediante una región `aria-live="polite"`.

## Celdas personalizadas

Para mostrar algo distinto al texto plano (badges, botones, dos líneas) proyectá un `ng-template` con la directiva `genericTableCell="<key de la columna>"`. La fila llega como contexto implícito. Las columnas sin template siguen mostrando el valor; la búsqueda, el orden y el filtro siguen usando `row[key]`.

```html
<generic-table [columns]="columns" [rows]="students">
  <ng-template genericTableCell="status" let-row>
    <generic-badge [tone]="row.status === 'Regular' ? 'success' : 'danger'"
      >{{ row.status }}</generic-badge
    >
  </ng-template>
</generic-table>
```

## Exportar a CSV

`exportable` muestra un botón en la barra de herramientas que descarga las filas que dejan la búsqueda, los filtros y el orden (todas las páginas, sin separadores) con todas las `columns` (también las secundarias que `compact` oculta en pantalla). Solo en el navegador y sin HTTP. `exportFileName` (por defecto `tabla.csv`), `exportLabel`, `exportOptions` (`ToCsvOptions`; por defecto BOM UTF-8 y escape de fórmulas) y `exportAnnouncementLabel` ajustan el resultado; `(exportCsv)` emite `{ fileName, rowCount }`. El conteo se anuncia en una región `aria-live`.

```html
<generic-table [columns]="columns" [rows]="rows" exportable exportFileName="alumnos" />
```

## Columnas redimensionables

`resizableColumns` agrega un tirador al borde de cada encabezado (excepto columnas con `resizable: false`). Es un `role="separator"` enfocable: con el mouse se arrastra; con el teclado, flechas izquierda/derecha cambian 10 px (50 px con Shift) y Home/End saltan al mínimo/máximo. `minColumnWidth` (48) y `maxColumnWidth` (1200) acotan el ancho; `[(columnWidths)]` expone los anchos en px por clave para persistirlos; `(columnResize)` emite `{ key, width }`. El valor actual se anuncia por `aria-valuenow`/`aria-valuetext`. `resizeHandleLabel` traduce el nombre accesible.

## Fijar columnas

La fijación por columna ya existe con `sticky: 'start' | 'end'` (ver "Scroll interno y columnas fijas"). `pinnableColumns` suma, de forma opcional, un botón en cada encabezado que recorre: fijar al inicio, fijar al final, soltar (`pinnable: false` lo excluye). La elección reemplaza el `sticky` de la columna, se expone con `[(columnPins)]` (`'start'`, `'end'` o `null` para soltada) y `(columnPinChange)`, y se anuncia en una región `aria-live`. El nombre accesible cambia con el estado siguiente (`pinLabel`, `pinAnnouncementLabel`). Las columnas fijas necesitan `width` o `minWidth`.

## Filtros por columna

Hoy `filterable` agrega un selector de valores exactos en la barra de herramientas. Para filtrar escribiendo, una columna con `filter: 'text'` muestra un campo bajo su encabezado que deja las filas cuyo valor contiene el texto (sin distinguir mayúsculas). Los filtros de varias columnas se combinan con Y, y con la búsqueda y los selectores `filterable`; cada cambio vuelve a la primera página y anuncia la cantidad de filas (`columnFilterAnnouncementLabel`). `[(columnFilterValues)]` expone los valores por clave y `columnFilterLabel` traduce el nombre accesible. Con paginación externa el filtro solo recorta las filas recibidas: recargá desde `columnFilterValuesChange`.

## Agrupar filas

`groupBy="role"` agrupa las filas de la página por el valor de esa columna bajo encabezados colapsables: un `<tbody>` por grupo con un `th scope="rowgroup"` que contiene un botón (`aria-expanded`, operable con Enter/Espacio). Los grupos aparecen en el orden de su primera fila y conservan el orden aplicado. `[(collapsedGroups)]` guarda los valores colapsados; `groupHeaderLabel`, `expandGroupLabel` y `collapseGroupLabel` ajustan los textos. Tiene prioridad sobre `separatorAsRowGroup` (los separadores no se dibujan). Con paginación, el agrupado se aplica a las filas de la página actual.

```html
<generic-table [columns]="columns" [rows]="rows" groupBy="role" [(collapsedGroups)]="collapsed" />
```

## Resaltado transitorio de filas

`rowHighlights` permite marcar filas recientemente actualizadas o creadas (identificadas por `rowKey`), pasando `{ key, eventId, tone?, label? }`.

- Un nuevo `eventId` para la misma clave reinicia el pulso; las claves que no están en la página renderizada al llegar la solicitud se ignoran (la tabla nunca cambia de página) y tampoco aparecen al paginar después dentro de la ventana de duración.
- El marcador combina borde izquierdo visible con una etiqueta opcional oculta para lectores de pantalla (`label`), y bajo `prefers-reduced-motion: reduce` queda estático durante toda su duración.
- `rowHighlightDuration` (4500 ms por defecto, `0` hasta quitar la entrada) controla la duración al iniciar cada resaltado; cambiar este input no reprograma los resaltados que ya están activos.

## Scroll virtual

`virtualScroll` renderiza solo las filas cercanas al viewport del contenedor con scroll, para páginas de miles de filas. Necesita `maxHeight` y filas de altura fija (`rowHeight`, 41 px por defecto; el texto largo se corta con elipsis en lugar de saltar de línea). `virtualOverscan` (6) suma filas arriba y abajo. Se ignora (se dibujan todas las filas) con filas expandibles, `groupBy` o `separatorAsRowGroup`. La posición se conserva para tecnologías de apoyo con `aria-rowcount` y `aria-rowindex`; el contenedor sigue siendo una región enfocable que se desplaza con el teclado. Usá un `pageSize` grande (o `pageSizeOptions` amplios) para aprovecharlo.

```html
<generic-table [columns]="columns" [rows]="rows" [pageSize]="5000" maxHeight="60vh" virtualScroll />
```

## Uso

```html
<generic-table
  [columns]="[
    { key: 'name', header: 'Nombre', sortable: true },
    { key: 'role', header: 'Rol', filterable: true },
    { key: 'xp', header: 'XP', sortable: true, align: 'right' }
  ]"
  [rows]="students"
  (rowClick)="open($event)"
/>

<generic-table
  [columns]="columns"
  [rows]="students"
  actionsMode="menu"
  actionsLabelKey="name"
  [actions]="[
    { id: 'edit', label: 'Editar' },
    { id: 'delete', label: 'Borrar', danger: true }
  ]"
  (actionClick)="onAction($event)"
/>
```
