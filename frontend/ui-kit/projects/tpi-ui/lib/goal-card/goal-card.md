# generic-goal-card

Tarjeta de la tienda del alumno para una meta colaborativa (pestaña «Metas colaborativas»). Muestra la recompensa, lo recaudado sobre el objetivo, el aporte del alumno y el tiempo que queda. Corresponde a la tarjeta de la grilla de `Tienda / Metas colaborativas / Alta fidelidad` en Figma.

Es presentacional: los textos de recompensa y progreso llegan escritos. La acción («Ver meta») se proyecta con `actions`.

## Cuándo usarlo

> Componente de dominio TPI. Ver el [catálogo](../../README.md#componentes-de-dominio-tpi).

- Grilla de metas colaborativas de la tienda del alumno.

## Alternativas

- [`generic-auction-card`](../auction-card/auction-card.md): subastas.
- [`generic-offer-card`](../offer-card/offer-card.md): ofertas del catálogo y la tarjeta de meta del docente.

## API

| Nombre           | Tipo                                          | Default   |
| ---------------- | --------------------------------------------- | --------- |
| `name`           | `string` (requerido)                          | —         |
| `status`         | `'open' \| 'reached' \| 'missed' \| 'paused'` | `'open'`  |
| `rewardLabel`    | `string`                                      | `''`      |
| `raised`         | `number` (requerido)                          | —         |
| `target`         | `number` (requerido)                          | —         |
| `progressLabel`  | `string`                                      | `''`      |
| `myContribution` | `number \| null`                              | `null`    |
| `endsAt`         | `Date \| string \| null`                      | `null`    |
| `locale`         | `string`                                      | `'es-AR'` |
| `labels`         | `Partial<GenericGoalCardLabels> \| null`      | `{}`      |

| Slot      | Contenido              |
| --------- | ---------------------- |
| `art`     | Ícono de la meta.      |
| `actions` | Botones de la tarjeta. |

- **Estados:** `open` cabecera verde azulada y contador; `reached` cabecera dorada y «Cerró dd/mm»; `missed` cabecera gris y «Cerró dd/mm»; `paused` cabecera gris y el contador detenido.
- **Barra:** la línea debajo de la cabecera es el progreso de la meta (`raised` sobre `target`), con `generic-progress`.
- **Aporte:** la pastilla «Tu aporte: N» solo aparece si `myContribution` es mayor que 0.
- **Montos:** se agrupan con `locale` («850.000 / 1.200.000»), también en el nombre de la barra; un `locale` inválido usa es-AR en lugar de fallar.

## Textos y accesibilidad

Todo texto visible o leído por lectores de pantalla es configurable con `labels`. Las claves en `null` o `undefined` mantienen el texto por defecto.

| Clave            | Default                                                        |
| ---------------- | -------------------------------------------------------------- |
| `statuses`       | `ABIERTA` / `CUMPLIDA` / `NO ALCANZADA` / `PAUSADA`            |
| `myContribution` | `amount => 'Tu aporte: N'` (monto ya formateado)               |
| `closedOn`       | `date => 'Cerró dd/mm'`                                        |
| `timeLeft`       | `'Tiempo restante'`                                            |
| `progress`       | `(raised, target) => 'N de M monedas'` (montos ya formateados) |

- El nombre de la meta es un `h3`.
- La barra tiene el nombre accesible «280 de 400 monedas».
- El estado es texto, no solo color.
- Sobre la parte clara de la cabecera, revisar el contraste de la barra con el diseño.

## Uso

```html
<generic-goal-card
  name="Sala de estudio del curso"
  rewardLabel="Recompensa solo para quienes aportan · 12 participantes"
  [raised]="280"
  [target]="400"
  progressLabel="70% · Faltan 120 monedas"
  [myContribution]="40"
  [endsAt]="goal.endsAt"
>
  <generic-button actions size="sm">Ver meta</generic-button>
</generic-goal-card>
```
