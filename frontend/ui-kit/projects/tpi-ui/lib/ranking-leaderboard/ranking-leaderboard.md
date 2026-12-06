# generic-ranking-leaderboard

Ranking gamificado: un podio escalonado con los tres primeros y una tabla semántica y ordenable con todos los estudiantes (avatar, nombre y tags, barra de XP, avance de actividades obligatorias, vidas perdidas). La fila de quien mira se destaca y se marca. Es presentacional: recibe filas ya calculadas y no sabe de backend.

## Cuándo usarlo

- Pantalla de ranking de un curso con podio y tabla.

## Alternativas

- [`generic-table`](../table/table.md): grilla tabular plana, sin podio ni celdas de juego.
- [`generic-xp-bar`](../xp-bar/xp-bar.md) / [`generic-progress`](../progress/progress.md): un solo indicador.

## API

| Nombre          | Tipo                            | Default                  |
| --------------- | ------------------------------- | ------------------------ |
| `items`         | `GenericRankingRow[]`           | `[]`                     |
| `currentUserId` | `string \| undefined`           | `undefined`              |
| `canManage`     | `boolean`                       | `false`                  |
| `caption`       | `string`                        | `'Ranking'`              |
| `podium`        | `boolean`                       | `true`                   |
| `labels`        | `Partial<GenericRankingLabels>` | `{}` (textos en español) |
| `sortChange`    | output `GenericRankingSort`     | `{ key, direction }`     |

`GenericRankingRow`: `{ id, rank, name, avatarUrl?, xp, mandatoryProgress? (0–100), livesLost?, tags?: { label, tone? }[] }`. `rank` define el podio y el orden inicial. Las barras de XP son relativas al mayor XP de la lista. La columna "Obligatorias" aparece solo si alguna fila trae `mandatoryProgress`; "Vidas perdidas" solo con `canManage` (qué filas y tags se pasan, como el tag `P90`, lo decide el host).

`sortChange` se emite al activar un encabezado (`rank`, `name`, `xp`, `mandatoryProgress`, `livesLost`); la tabla se reordena sola. El podio no cambia con el orden.

## Accesibilidad

- `<table>` con `<caption>` (oculto, de `caption`), `<th scope="col">` y `aria-sort` en la columna ordenada; cada encabezado es un botón nativo.
- Una región `role="status"` anuncia el orden ("Ordenado por XP, descendente").
- El podio es solo visual (`aria-hidden`): repite lo que dicen las primeras filas de la tabla. La medalla es un disco con el número del puesto; el color solo lo decora.
- La fila propia lleva `aria-current="true"`, un badge "Vos" (`labels.you`) y una barra a la izquierda, no solo color. Las barras de progreso son decorativas: el número está al lado como texto.
- En pantallas angostas la tabla scrollea horizontalmente dentro de su contenedor.

## Uso

```html
<generic-ranking-leaderboard
  caption="Ranking del curso"
  [items]="rows()"
  [currentUserId]="me.id"
  [canManage]="isTeacher()"
  (sortChange)="track($event)"
/>
```
