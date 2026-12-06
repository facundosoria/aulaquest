# generic-streak-flame

Indicador de racha de días consecutivos (patrón de gamificación común), con un ícono de fuego y el número de días. En apariencia `sober` se muestra como `{days} días`, sin llama.

Cuando `active` es `false` (la racha se perdió), el componente se muestra atenuado y en escala de grises.

El host expone `role="status"` y `aria-label`: `"Racha de {days} {unit}"` cuando está activa, o `"Racha perdida"` cuando no.

## Cuándo usarlo

> Componente de dominio TPI. Ver el [catálogo](../../README.md#componentes-de-dominio-tpi).

- Racha de días consecutivos.

## Alternativas

- [`generic-stat`](../stat/stat.md): otro número.

## API

| Nombre   | Tipo                 | Default |
| -------- | -------------------- | ------- |
| `days`   | `number` (requerido) | —       |
| `active` | `boolean`            | `true`  |

## Textos y accesibilidad

Todo texto visible o leído por lectores de pantalla es configurable. Los defaults están en
español para no cambiar el render actual; una app en otro idioma debe pasar estos inputs.

| Nombre            | Tipo                                     | Default                          |
| ----------------- | ---------------------------------------- | -------------------------------- |
| `activeLabel`     | `(days: number, unit: string) => string` | `` `Racha de ${days} ${unit}` `` |
| `lostLabel`       | `string`                                 | `'Racha perdida'`                |
| `dayUnitSingular` | `string`                                 | `'día'`                          |
| `dayUnitPlural`   | `string`                                 | `'días'`                         |
| `dayUnit`         | `string \| undefined`                    | `undefined`                      |

Configurá `dayUnitSingular` y `dayUnitPlural` para localizar la unidad según la cantidad de días (singular si `days === 1`, plural en caso contrario, incluyendo 0).

Si se especifica `dayUnit`, este valor tiene precedencia sobre `dayUnitSingular` y `dayUnitPlural`. Si se omite o queda vacío, se resuelve con la unidad singular o plural correspondiente.

La función `activeLabel` recibe los días y la unidad resuelta: `(days: number, unit: string) => string`. Las funciones preexistentes que solo reciben `(days: number)` siguen siendo compatibles. El nombre accesible (`aria-label`) utiliza la misma unidad resuelta.

## Uso

```html
<generic-streak-flame [days]="12" /> <generic-streak-flame [days]="0" [active]="false" />
```
