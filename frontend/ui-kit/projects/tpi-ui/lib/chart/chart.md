# generic-chart

Gráficos SVG propios: barras, línea y dona. Sin Chart.js ni ninguna lib.

## Cuándo usarlo

- Gráfico simple de barras, línea o dona.

## Alternativas

- [`generic-stat`](../stat/stat.md): un único número.
- [`generic-progress`](../progress/progress.md): un avance 0–100 %.

## API

| Nombre         | Tipo                                        | Default                 |
| -------------- | ------------------------------------------- | ----------------------- |
| `type`         | `'bar' \| 'line' \| 'donut'`                | `'bar'`                 |
| `data`         | `GenericChartPoint[]`                       | `[]`                    |
| `caption`      | `string`                                    | `''`                    |
| `height`       | `number \| undefined`                       | `undefined`             |
| `valueFormat`  | `((value: number) => string) \| null`       | `null`                  |
| `showValues`   | `boolean \| 'auto' \| (string \| number)[]` | `'auto'`                |
| `labelMode`    | `'all' \| 'auto' \| 'rotate'`               | `'auto'`                |
| `valueAxis`    | `boolean`                                   | `false`                 |
| `max`          | `number \| undefined`                       | `undefined`             |
| `barWidth`     | `number \| undefined` (px)                  | `undefined`             |
| `barGap`       | `number \| undefined` (px)                  | `undefined`             |
| `summaryText`  | `(count, max) => string`                    | `'N valores, máximo X'` |
| `view`         | `'chart' \| 'table' \| 'both'` (model)      | `'chart'`               |
| `viewSelector` | `boolean`                                   | `false`                 |
| `viewLabels`   | `GenericChartViewLabels`                    | Spanish wording         |

Renderiza el mismo SVG que el mockup (viewBox 300×160): barras con un único color de acento y valor encima, línea con puntos (`.tpi-chart-dot`) y dona con el total en el centro y leyenda "etiqueta · valor". `color` en un punto solo pisa el color del segmento/barra. `height` es opcional: sin él el gráfico mantiene la proporción del viewBox.

La dona muestra hasta ocho entradas de leyenda en el viewBox 300×160: hasta cinco van separadas 28 unidades y, desde la sexta, se acercan hasta un mínimo de 16. Desde la novena, el viewBox crece en alto lo justo para dibujarlas todas y la dona se recentra. Barras y línea siempre usan 300×160.

## Uso

```html
<generic-chart
  type="bar"
  caption="Entregas por semana"
  [data]="[{ label: 'Lun', value: 12 }, { label: 'Mar', value: 8 }]"
/>
```

## Muchas columnas

Los inputs nuevos son opcionales y, con pocas barras, el dibujo es el mismo de siempre.

- `valueFormat` da formato a los valores (moneda, idioma) en las etiquetas, el eje, los `<title>`, la leyenda y el nombre accesible. Sin él se imprime el número tal cual.
- `showValues` controla el valor sobre cada barra: con `'auto'` se oculta cuando no entra sin pisarse, `true` lo fuerza y `false` lo quita.
- `labelMode` controla las etiquetas de categoría: `'auto'` muestra una de cada _n_ para que no se pisen (siempre la primera), `'all'` las muestra todas y `'rotate'` las inclina 45° y reserva espacio abajo y a la derecha.
- `valueAxis` dibuja un eje de valores con 5 marcas (0, 25 %, 50 %, 75 % y 100 % de la escala), formateadas con `valueFormat`. Las marcas no se redondean a números "lindos".
- `max` fija el tope de la escala para que gráficos paginados o comparados compartan la misma. Un `max` que no es positivo se ignora. Un valor mayor que `max` se dibuja al tope de la escala (la barra llega arriba y el punto de la línea queda en el borde superior), pero su etiqueta y su `<title>` muestran el valor real.

```html
<generic-chart
  type="bar"
  caption="Costo por día"
  [data]="costByDay"
  [valueFormat]="formatUsd"
  [valueAxis]="true"
/>
```

## Barras en px (`barWidth`, `barGap`)

Con `barWidth` un gráfico de barras pasa a **modo píxel**: se dibuja en px reales, así que las barras y el texto mantienen su tamaño aunque el contenedor sea ancho o haya pocas barras.

Hay dos formas de repartir las columnas, según haya `barGap` o no:

- **Ancho del contenedor (sin `barGap`):** las columnas se reparten el ancho disponible y cada barra queda centrada en la suya. El ancho se mide sobre el contenido del `<figure>` (sin su padding) con `ResizeObserver`, también si el gráfico arranca en vista de tabla. Hasta la primera medición el dibujo queda oculto (`visibility: hidden`) para que no salte de tamaño.
- **Paso fijo (con `barGap` de 0 o más):** cada columna mide `barWidth + barGap` y el svg ocupa justo ese ancho. Si es más ancho que la tarjeta, se desplaza de costado: el área tiene `overflow-x: auto`, se puede enfocar con Tab (para moverla con las flechas) y lleva como nombre el `caption`.

Además:

- `barWidth` es el ancho de cada barra en px. Si la columna es más angosta, la barra se achica para no pisar la siguiente.
- Un `barWidth` que no es un número positivo (0, negativo, `NaN`) deja el modo píxel apagado. Un `barGap` negativo o no finito se ignora y el gráfico usa el ancho del contenedor.
- `height` es en modo píxel el alto real del dibujo (por defecto 160 px), incluidas las etiquetas de abajo.
- Solo aplica a `type="bar"`; en línea y dona se ignora.

## Tono, segunda línea y valores elegidos

- `GenericChartPoint.tone: 'muted'` dibuja la barra más clara (por ejemplo un período que sigue abierto). El color es el acento mezclado al 85 % con el fondo del gráfico: mantiene al menos 3:1 contra ese fondo en los temas claro y oscuro (en la paleta neón oscura el acento entero ya queda por debajo de 3:1).
- `GenericChartPoint.sublabel` agrega una segunda línea bajo la etiqueta («en curso»), del mismo tamaño que la etiqueta (11 px). Se lee entre paréntesis junto con la etiqueta en el nombre accesible, el `<title>` de la barra y la tabla («S12 (en curso) 140»). No se dibuja con `labelMode="rotate"`, pero se sigue leyendo.
- `showValues` acepta una lista de etiquetas o índices para mostrar el valor solo en esas barras (`[showValues]="['S5', 11]"`). Una lista vacía no muestra ninguno. En línea y dona no hay valores sobre los puntos, así que la lista no dibuja nada.

```html
<generic-chart
  caption="Actividad por semana"
  [data]="activityByWeek"
  [barWidth]="44"
  [height]="220"
  [max]="500"
  [valueAxis]="true"
  [showValues]="['S5', 'S9']"
/>
```

## Tamaño del texto

El gráfico se dibuja en un lienzo de 300×160 (más alto en una dona de nueve entradas o más) que se estira al ancho de su contenedor, y el texto escala con él: las etiquetas miden 11 unidades del lienzo, así que en un contenedor de 330 px se ven de unos 12 px y en uno de 1070 px, de unos 39 px. Un gráfico a todo el ancho de una página se ve con letras enormes.

Con `barWidth` (modo píxel) esto no pasa: el texto queda en 11 px. Para el resto, ponelo en un contenedor de ancho acotado (una tarjeta o una columna de una grilla, como en el showcase) o limitá el alto con `height`: el dibujo se ajusta a ese alto sin deformarse. `height` es siempre el alto literal en px: si una dona de nueve entradas o más agranda su viewBox, el dibujo se achica para entrar en ese alto.

## Nombre accesible

El gráfico es una imagen (`role="img"`) y su nombre accesible depende de cuántos puntos tenga:

- **Hasta 24 puntos:** lista cada uno con su valor ("Lun 12, Mar 8, …"), con `valueFormat` aplicado.
- **Desde 25 puntos:** un resumen con la cantidad y el máximo ("Costo por día, 366 valores, máximo US$ 7.00"). Con tantos puntos, leerlos de corrido no sirve: no se puede saltar de uno a otro. Si hay `caption`, va al principio.

El resumen no incluye el detalle de cada punto. Si quien usa el gráfico necesita los valores exactos, tiene que mostrarlos por otro lado (una tabla o una lista).

`summaryText` cambia el texto del resumen. Recibe la cantidad de puntos y el máximo ya formateado:

```html
<generic-chart
  caption="Daily cost"
  [data]="costByDay"
  [summaryText]="(count, max) => count + ' values, highest ' + max"
/>
```

## Vista accesible (gráfico, tabla o ambos)

`view` elige qué se muestra: el dibujo (`'chart'`, por defecto), una tabla de datos (`'table'`) o las dos cosas (`'both'`). Es un `model`, así que se puede enlazar con `[(view)]`. La tabla se deriva de `data` (mismos puntos y mismo `valueFormat`), con `<caption>` si hay `caption` y encabezados de columna y de fila.

Con `viewSelector` se dibuja arriba un selector (`generic-segmented`, grupo con nombre accesible, botones con `aria-pressed`) para que quien usa el gráfico alterne entre las tres vistas. `viewLabels` cambia el texto del selector y de los encabezados de la tabla. El color nunca es la única señal: la tabla ofrece los valores exactos como texto.

```html
<generic-chart caption="Entregas por semana" [data]="weeks" viewSelector />
```
