# generic-offer-card

Tarjeta de oferta del mercado: columna de arte, tipo, nombre, efecto, precio y datos (stock, vigencia). Las acciones se proyectan, así la misma tarjeta sirve para el catálogo del profesor y la tienda del alumno.

## Cuándo usarlo

> Componente de dominio TPI. Ver el [catálogo](../../README.md#componentes-de-dominio-tpi).

- Oferta del mercado con precio y stock.

## Alternativas

- [`generic-content-card`](../content-card/content-card.md): otros listados.

## API

| Nombre         | Tipo                                                           | Default       |
| -------------- | -------------------------------------------------------------- | ------------- |
| `name`         | `string \| null \| undefined` (requerido)                      | —             |
| `typeLabel`    | `string` (requerido)                                           | —             |
| `effect`       | `string`                                                       | `''`          |
| `price`        | `number \| null` (requerido)                                   | —             |
| `facts`        | `(string \| { text: string; urgent?: boolean })[]`             | `[]`          |
| `tone`         | `primary \| secondary \| gold \| success \| danger \| neutral` | `'primary'`   |
| `paused`       | `boolean`                                                      | `false`       |
| `status`       | `string`                                                       | `''`          |
| `showArt`      | `boolean`                                                      | `true`        |
| `pendingLabel` | `string`                                                       | `'Pendiente'` |

Un fact con `urgent: true` se pinta en rojo (por ejemplo "Agotada"). Con `paused` el arte se vuelve gris y `status` muestra el estado ("Pausada"). Sin contenido en `[actions]` la fila de acciones no se renderiza (modo lectura).

## Slots

- `[art]`: dibujo del ítem (por ejemplo `generic-item-icon`).
- `[actions]`: botones. Quedan por encima de `[overlay]`, igual que los links o botones de cualquier otro slot.
- `[heading]`: módulo chico junto al nombre (por ejemplo un `generic-item-icon` de 24px en la variante sin arte).
- `[notes]`: contenido libre debajo del efecto.
- `[overlay]`: un `<button>` (o `<a>`) nativo, proyectado directamente, con nombre accesible que cubre toda la
  tarjeta. Va primero en el orden de teclado y el anillo de foco se dibuja sobre la tarjeta.

## Sin arte y valores pendientes

- `showArt` (`true`): en `false` no se renderiza la columna de arte y la tarjeta queda en una sola columna.
- `price` en `null` explícito (o `name` vacío) muestra `pendingLabel` (`'Pendiente'`), sin el ícono de moneda,
  por ejemplo en la vista previa de una oferta que todavía no tiene precio. Sin precio no hay descuento.

```html
<generic-offer-card name="Elixir" typeLabel="Poción" [price]="null" [showArt]="false">
  <generic-item-icon heading kind="xp-boost" [size]="24" />
  <button overlay type="button" aria-label="Ver Elixir" (click)="open()"></button>
  <p notes>Precio a definir</p>
</generic-offer-card>
```

## Textos y accesibilidad

Todo texto visible o leído por lectores de pantalla es configurable. Los defaults están en
español para no cambiar el render actual; una app en otro idioma debe pasar estos inputs.

| Nombre         | Tipo     | Default       |
| -------------- | -------- | ------------- |
| `priceTerm`    | `string` | `'Precio'`    |
| `factTerm`     | `string` | `'Dato'`      |
| `pendingLabel` | `string` | `'Pendiente'` |

## Uso

```html
<generic-offer-card
  name="Escudo rúnico"
  typeLabel="Escudo"
  effect="Absorbe 2 fallos"
  [price]="350"
  [facts]="['10 de 10 disponibles']"
>
  <generic-item-icon art kind="shield" [tier]="2" [size]="44" />
  <generic-button actions size="sm">Comprar</generic-button>
</generic-offer-card>
```

## Additional presentation APIs (0.10.0)

`density`: comfortable (default) or compact. `view`: cards (default) or list. `hint` and the facts reserve their lines even when empty in the comfortable card; in `compact` or `list` empty rows take no room, so the height follows the content. From 760px the `list` columns keep their width even when empty, so rows stay aligned with each other. `discount`: null (default) or `{ was: number; endsLabel?: string }`; localized terms: `dealLabel`, `wasTerm`, `discountTerm`. The consumer formats deadline text. The price and facts now share a bottom-aligned block with projected actions. List layout falls back to cards below a 760px component width. See [migration examples](../../../../docs/marketplace-ui-capabilities.md#offers-and-resources).
