# generic-auction-card

Tarjeta de la tienda del alumno para una subasta (pestaña «Subastas»). Muestra el ítem, la etapa, el modo de puja, la oferta líder, la oferta del alumno y el tiempo que queda. Corresponde a la tarjeta de la grilla de `Tienda / Subastas / Alta fidelidad` en Figma.

Es presentacional: no pide datos ni ordena. Las acciones («Ver reglas», «Ver subasta») se proyectan con `actions`.

## Cuándo usarlo

> Componente de dominio TPI. Ver el [catálogo](../../README.md#componentes-de-dominio-tpi).

- Grilla de subastas de la tienda del alumno.

## Alternativas

- [`generic-offer-card`](../offer-card/offer-card.md): ofertas del catálogo y la tarjeta de subasta del docente.
- [`generic-goal-card`](../goal-card/goal-card.md): metas colaborativas.

## API

| Nombre       | Tipo                                        | Default     |
| ------------ | ------------------------------------------- | ----------- |
| `name`       | `string` (requerido)                        | —           |
| `kind`       | `ItemKind \| null`                          | `null`      |
| `tier`       | `number \| undefined`                       | `1`         |
| `stage`      | `'running' \| 'advanced' \| 'closing'`      | `'running'` |
| `status`     | `'open' \| 'paused' \| 'closed'`            | `'open'`    |
| `blind`      | `boolean`                                   | `false`     |
| `leadingBid` | `number \| null`                            | `null`      |
| `myBid`      | `number \| null`                            | `null`      |
| `winning`    | `boolean`                                   | `false`     |
| `startsAt`   | `Date \| string \| null`                    | `null`      |
| `endsAt`     | `Date \| string \| null`                    | `null`      |
| `locale`     | `string`                                    | `'es-AR'`   |
| `labels`     | `Partial<GenericAuctionCardLabels> \| null` | `{}`        |

| Slot      | Contenido                                  |
| --------- | ------------------------------------------ |
| `art`     | Ícono del ítem, solo si no se pasa `kind`. |
| `actions` | Botones de la tarjeta.                     |

- **Color de la cabecera:** fijo según `kind`: escudo azul, XP violeta, vidas rojo, monedas dorado; el resto neutro. Con `kind`, el ícono lo dibuja el componente; `tier` elige el nivel del sprite (el escudo 2 es el blanco y celeste del diseño).
- **Barra de tiempo:** el componente calcula el tiempo transcurrido a partir de `startsAt` y `endsAt`, y la actualiza con cada tick del contador. El color depende de la etapa: `running` verde, `advanced` dorado, `closing` rojo. Sin fechas, o con la subasta cerrada, no hay barra.
- **Pastilla de arriba:** «VA GANANDO» con `winning`; si no, «Tu oferta: N» cuando `myBid` es mayor que 0. Una subasta cerrada no muestra ninguna de las dos.
- **Montos:** se agrupan con `locale` («1.200.000»); un `locale` inválido usa es-AR en lugar de fallar.
- **Subasta ciega o sin oferta:** con `blind` o `leadingBid` en `null` se ve «Oculta» y se lee «Oferta líder oculta».
- **Pausada:** el contador se detiene, la cabecera pasa a gris y el estado dice «PAUSADA».
- **Cerrada:** cabecera gris, «Cerró dd/mm» en lugar del contador y el estado «CERRADA». Las acciones se mantienen, para ver el resultado.

## Textos y accesibilidad

Todo texto visible o leído por lectores de pantalla es configurable con `labels`. Las claves en `null` o `undefined` mantienen el texto por defecto.

| Clave             | Default                                          |
| ----------------- | ------------------------------------------------ |
| `stages`          | `EN CURSO` / `AVANZADA` / `POR CERRAR`           |
| `paused`          | `'PAUSADA'`                                      |
| `closed`          | `'CERRADA'`                                      |
| `visibleMode`     | `'Puja visible'`                                 |
| `blindMode`       | `'Ciega'`                                        |
| `leadingBid`      | `'Oferta líder'`                                 |
| `hiddenBid`       | `'Oculta'`                                       |
| `hiddenBidSpoken` | `'Oferta líder oculta'`                          |
| `winning`         | `'VA GANANDO'`                                   |
| `myBid`           | `amount => 'Tu oferta: N'` (monto ya formateado) |
| `closedOn`        | `date => 'Cerró dd/mm'`                          |
| `timeLeft`        | `'Tiempo restante'`                              |
| `elapsed`         | `'Tiempo transcurrido de la subasta'`            |

- El nombre del ítem es un `h3`.
- El contador reusa `generic-countdown-timer` con el formato `duration` («02:14:09», «1 d 03:20:11»), que anuncia el vencimiento una sola vez.
- La barra de tiempo reusa `generic-progress` con nombre accesible.
- La etapa y «VA GANANDO» son texto, no solo color.

## Uso

```html
<generic-auction-card
  name="Escudo reforzado"
  kind="shield"
  stage="closing"
  [leadingBid]="380"
  [winning]="true"
  [startsAt]="auction.startsAt"
  [endsAt]="auction.endsAt"
>
  <generic-button actions variant="secondary" size="sm">Ver reglas</generic-button>
  <generic-button actions size="sm">Ver subasta</generic-button>
</generic-auction-card>
```
