# generic-input

Campo de texto genérico con `[(value)]`.

## Cuándo usarlo

- Texto de una línea en un formulario.

## Alternativas

- [`generic-textarea`](../textarea/textarea.md): texto largo.
- [`generic-search-field`](../search-field/search-field.md): buscar.

## API

| Nombre                    | Tipo                            | Default                   |
| ------------------------- | ------------------------------- | ------------------------- |
| `label`                   | `string`                        | `''`                      |
| `ariaLabel`               | `string`                        | `''`                      |
| `type`                    | `string`                        | `'text'`                  |
| `placeholder`             | `string`                        | `''`                      |
| `hint`                    | `string`                        | `''`                      |
| `labelInfo`               | `string`                        | `''`                      |
| `labelInfoLabel`          | `string`                        | `'Más información sobre'` |
| `error`                   | `string`                        | `''`                      |
| `required`                | `boolean`                       | `false`                   |
| `disabled`                | `boolean`                       | `false`                   |
| `value`                   | `string` (model)                | `''`                      |
| `autocomplete`            | `string`                        | `''`                      |
| `name`                    | `string`                        | `''`                      |
| `inputmode`               | `string`                        | `''`                      |
| `minlength`               | `number \| undefined`           | `undefined`               |
| `maxlength`               | `number \| undefined`           | `undefined`               |
| `min`                     | `string \| number \| undefined` | `undefined`               |
| `max`                     | `string \| number \| undefined` | `undefined`               |
| `step`                    | `string \| number \| undefined` | `undefined`               |
| `revealable`              | `boolean`                       | `false`                   |
| `revealLabel`             | `string`                        | `'Mostrar contraseña'`    |
| `hideLabel`               | `string`                        | `'Ocultar contraseña'`    |
| `prefix`                  | `string`                        | `''`                      |
| `unit`                    | `string`                        | `''`                      |
| `ariaDescribedBy`         | `string`                        | `''`                      |
| `inline`                  | `boolean`                       | `false`                   |
| `labelHidden`             | `boolean`                       | `false`                   |
| `chars`                   | `number \| undefined`           | `undefined`               |
| `stepper`                 | `boolean`                       | `true`                    |
| `decreaseLabel`           | `string`                        | `'Disminuir'`             |
| `increaseLabel`           | `string`                        | `'Aumentar'`              |
| `quickAmounts`            | `readonly number[]`             | `[]`                      |
| `quickAmountLabel`        | `string`                        | `'+{amount}'`             |
| `quickAmountAriaLabel`    | `string`                        | `'Sumar {amount}'`        |
| `maxAmountLabel`          | `string`                        | `''`                      |
| `maxAmountAriaLabel`      | `string`                        | `''`                      |
| `quickAmountAnnouncement` | `string`                        | `'Valor: {value}'`        |
| `coin`                    | `boolean`                       | `false`                   |
| `coinLabel`               | `string`                        | `'monedas'`               |
| `size`                    | `'md' \| 'lg'`                  | `'md'`                    |

Método público: `focus(options?: FocusOptions)` mueve el foco al `<input>` nativo.

## Uso

```html
<generic-input label="Usuario" placeholder="tami" [(value)]="username" />
```

## Atributos nativos

`autocomplete`, `name`, `inputmode`, `minlength`, `maxlength`, `min`, `max` y `step` se reenvían al `<input>` nativo. `min`/`max` aceptan números o, para `type="date"`/`"time"`, el texto en el formato del campo (`'2026-03-01'`, `'08:00'`); el calendario nativo deshabilita las fechas fuera del rango. Cuando están vacíos el
atributo **no se renderiza**, así el navegador aplica su default.

`autocomplete` no es decorativo: WCAG 1.3.5 pide identificar el propósito del campo, y es lo que habilita el
autocompletado de contraseñas y el código de un solo uso.

```html
<generic-input label="Usuario" autocomplete="username" name="username" [(value)]="user" />
<generic-input
  label="Contraseña"
  type="password"
  autocomplete="current-password"
  revealable
  [(value)]="pass"
/>
<generic-input
  label="Código"
  inputmode="numeric"
  autocomplete="one-time-code"
  [maxlength]="6"
  [(value)]="code"
/>
```

## Prefijo y unidad

`prefix` y `unit` dibujan un texto corto **dentro** del control, antes y después del valor
(`$ 1500`, `250 XP`, `3 vidas`). El borde, el anillo de foco y el estado de error rodean todo el
conjunto, y un click sobre el prefijo, la unidad o el margen interior enfoca el campo. El texto no
se lee como contenido aparte: el control lo referencia con `aria-describedby`, así que el lector
anuncia `250, XP`.

```html
<generic-input label="Recompensa" type="number" unit="XP" [(value)]="xp" />
<generic-input label="Precio" type="number" prefix="$" [(value)]="price" />
```

## Números: − y +

Con `type="number"` el campo dibuja un botón **−** a la izquierda y un **+** a la derecha, afuera
del borde y con la misma forma que los botones del paginador, en lugar de las flechas del
navegador. Suben o bajan un `step` respetando `min` y
`max` (el botón se deshabilita al llegar al límite) y emiten `value` igual que al escribir. Las
flechas ↑/↓ del teclado siguen funcionando, por eso los botones no entran en el orden de Tab; un
click no le saca el foco al campo. Sus nombres accesibles son `decreaseLabel` e `increaseLabel`.
`stepper="false"` los quita; en un campo `inline` no se dibujan.

```html
<generic-input label="Cupo" type="number" [min]="1" [max]="40" [(value)]="seats" />
```

## Montos rápidos y moneda

Para pujar en una subasta o aportar a una meta, un campo `type="number"` puede sumar **montos
rápidos**: una fila de botones debajo del campo (`quickAmounts`, por ejemplo `[10, 50]` dibuja
«+10» y «+50»).

- Cada botón suma su monto al valor. Si el campo está vacío o por debajo de `min`, arranca desde
  `min` (o 0). Solo se dibujan montos positivos.
- El resultado baja al valor anterior de la grilla de `step` contada desde `min` (o 0), así nunca
  suma más de lo que dice, y se redondea a los decimales en juego: con `step="0.1"`, `0.1` + `0.2`
  da `0.3`; con `step="5"`, `3` + `10` da `10`.
- Un botón se deshabilita si su resultado pasaría el tope (ver «Todo») o si la grilla deja el
  valor donde estaba (con `step="10"`, «+5» sobre `400`).
- Al usar − / + o escribir a mano, el último anuncio se borra.
- `maxAmountLabel` agrega un botón más (por ejemplo «Todo») que pone el valor en `max`. Si `max`
  no cae en la grilla de `step`, usa el último valor válido por debajo (con `min=160`, `max=401` y
  `step=10`, pone `400`), así el campo nativo nunca queda en `stepMismatch`. Solo se deshabilita
  sin `max` o con el valor justo en ese tope; si el valor quedó por encima, lo baja.
- Con `disabled` o `readonly` se deshabilitan todos.
- `quickAmountLabel` es el texto visible y `quickAmountAriaLabel` el nombre accesible; cada
  `{amount}` se reemplaza por el monto («Sumar 10 monedas»). Los montos pueden repetirse.
- Después de un click, la región `aria-live="polite"` del campo (la misma del error y la ayuda)
  anuncia el valor nuevo (`quickAmountAnnouncement`, con `{value}`), también si es el mismo de
  antes. Al escribir a mano, el anuncio se borra.
- Los botones están en un `role="group"` con el nombre del campo y sí entran en el orden de Tab
  (a diferencia de − y +, que se reemplazan con las flechas del teclado).

`coin` dibuja la moneda pixelada adentro del campo, después del valor (18 px, o 24 px en `lg`).
El dibujo es decorativo, pero la moneda se lee igual que `unit`: un texto oculto (`coinLabel`,
`'monedas'` por defecto) entra en `aria-describedby` después del prefijo y antes de la unidad, así
«Tu puja, 160» se lee «160, monedas». Con `coinLabel` vacío no se lee. `size="lg"` agranda el campo y los botones − y + para el
monto centrado de una puja: 64 px de alto y cifras de 42 px, que se achican con el ancho del campo
para que un monto largo, la moneda y los botones entren en una pantalla angosta. Se pueden fijar
con `--tpi-input-lg-height` y `--tpi-input-lg-font-size`.

```html
<generic-input
  label="Tu puja"
  type="number"
  size="lg"
  align="center"
  coin
  [min]="160"
  [max]="balance"
  [quickAmounts]="[10, 50]"
  quickAmountAriaLabel="Sumar {amount} monedas"
  maxAmountLabel="Todo"
  maxAmountAriaLabel="Usar todo el saldo"
  [(value)]="bid"
/>
```

## Sin label visible

Cuando el campo vive en una fila que ya se explica sola (una tabla de opciones), dejá `label`
vacío y pasá `ariaLabel`. Se usa solo si no hay `label`, igual que en `generic-select`.

```html
<generic-input ariaLabel="Vidas de la opción 2" type="number" unit="vidas" [(value)]="lives" />
```

## En línea

`inline` pone el campo sobre una línea de texto o de código, por ejemplo un blanco a completar
dentro de un fragmento. El host fluye en la línea, el control toma la fuente de alrededor con un
alto compacto (24px como mínimo, el tamaño de objetivo de WCAG 2.5.8) y, si el label se ve, queda
al lado del control.

El hint y el error no se muestran: siguen en el DOM, el control los referencia con
`aria-describedby` y la región viva anuncia el error. El control conserva el borde de error, pero
como el texto no se ve, la pantalla tiene que mostrarlo en otro lado (por ejemplo, un resumen arriba
del código).

`labelHidden` oculta el label solo a la vista: sigue siendo el `<label for>` del control y le da el
nombre accesible. Funciona en cualquier modo; en línea es lo habitual, porque un label visible
cortaría el código.

`chars` fija el ancho en caracteres de la fuente del control. Es exacto en una fuente monoespaciada;
en una proporcional, `1ch` es el ancho del `0`. Sin `chars`, un campo en línea se ajusta a su valor o
a su placeholder (4 caracteres como mínimo) y crece mientras se escribe, y un campo en bloque ocupa
todo el ancho.

```html
<pre><code>int total = <generic-input inline labelHidden label="Blanco 1" [(value)]="blank1" />;</code></pre>
```

## Descripciones externas

`ariaDescribedBy` recibe ids (separados por espacio) de elementos de la pantalla que también
describen el campo, por ejemplo una línea de ayuda compartida por los campos de días, horas y
minutos. Se suman después del error y el hint propios; los repetidos se descartan.

```html
<p id="duration-help">Entre 1 hora y 30 días.</p>
<generic-input label="Días" type="number" ariaDescribedBy="duration-help" [(value)]="days" />
<generic-input label="Horas" type="number" ariaDescribedBy="duration-help" [(value)]="hours" />
```

## Foco programático

`focus()` devuelve el foco al campo, por ejemplo después de cerrar una confirmación que se
abrió desde él.

```ts
readonly field = viewChild.required(GenericInput);
// ...
this.field().focus();
```

## Mostrar/ocultar contraseña

`revealable` agrega un botón que alterna el `type` entre `password` y `text`. Solo aplica cuando
`type="password"`; en cualquier otro tipo se ignora, porque revelar un campo que ya es visible no significa
nada.

El botón es un `toggle` real: expone `aria-pressed` y su nombre accesible cambia de estado
(`revealLabel` ↔ `hideLabel`). Se deshabilita junto con el campo.

## Accesibilidad

- El `<label>` es **explícito**, con `for` apuntando al `id` generado del control. Antes el componente
  envolvía todo en un `<label>` implícito, lo que es incompatible con el botón de revelar: `button` es un
  elemento labelable y adentro de un `<label>` deja ambiguo a qué control etiqueta.
- El hint y el error llevan `id` y el control los referencia con `aria-describedby`, así el lector de
  pantalla los anuncia (WCAG 3.3.1 y 4.1.2). Con `error` se muestran los dos: el `aria-describedby` nombra
  primero el error, después el prefijo y la unidad, el hint y por último los ids de `ariaDescribedBy`. El error y el hint viven en una región
  `aria-live="polite"` siempre montada, así un error nuevo se anuncia una vez sin interrumpir.
- Con `error` el control queda con `aria-invalid="true"`.
- Los `id` se generan por instancia, así que podés tener varios campos en la misma pantalla sin colisión.

`variant="borderless"` removes the control box while preserving the keyboard focus ring. Use
`align="center"` for centered values such as grouped bid inputs.

## Información junto a la etiqueta

Con `labelInfo` aparece un ícono de información pegado a la etiqueta; su texto se muestra en un tooltip y queda enlazado al control con `aria-describedby`. `hint` sigue siendo el texto fijo debajo del campo. Detalles en [`generic-label-info`](../label-info/label-info.md).

```html
<generic-input label="Puntaje" labelInfo="Puntos que suma el desafío." />
```
