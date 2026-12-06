# Pipes de formato

Pipes standalone puros construidos sobre `Intl`. El locale, la zona horaria y la hora de referencia son argumentos explícitos, así que la salida es determinista. El locale por defecto es `es-AR` (`GENERIC_FORMAT_DEFAULT_LOCALE`); un locale inválido vuelve a él. Los valores vacíos, `null`, `undefined` e inválidos se renderizan como `''`.

| Pipe                  | Firma                                            | Ejemplo                                          |
| --------------------- | ------------------------------------------------ | ------------------------------------------------ |
| `genericDate`         | `(value, format = 'medium', locale?, timeZone?)` | `d \| genericDate:'short':'es-AR':'UTC'`         |
| `genericNumber`       | `(value, options?, locale?)`                     | `n \| genericNumber:{ maxFractionDigits: 2 }`    |
| `genericCurrency`     | `(value, currency = 'ARS', locale?, options?)`   | `p \| genericCurrency:'USD':'en-US'`             |
| `genericFileSize`     | `(bytes, options?, locale?)`                     | `size \| genericFileSize` da `1,5 MB`            |
| `genericRelativeTime` | `(value, now = Date.now(), locale?)`             | `d \| genericRelativeTime:now` da `hace 3 horas` |

## Notas

- `genericDate` presets: `short`, `medium`, `long`, `time`, `datetime`, o cualquier `Intl.DateTimeFormatOptions`. Sin `timeZone` se usa la zona del entorno; definila en los tests.
- `genericFileSize` escala por `1024` por defecto (`base: 1000` está disponible), usa las unidades `B KB MB GB TB PB` y promueve los valores que al redondear llegan a la unidad siguiente (`1023.99 KB` pasa a `1 MB`). Los valores negativos se renderizan como `''`.
- `genericRelativeTime` elige segundo, minuto, hora, día, semana, mes o año y trunca hacia cero. Pasá `now` explícitamente para una salida pura y testeable.

## Accesibilidad

La salida es texto plano. Para el tiempo relativo, exponé también el valor absoluto:

```html
<time [attr.datetime]="when.toISOString()" [title]="when | genericDate: 'datetime'">
  {{ when | genericRelativeTime: now }}
</time>
```

## Uso

```ts
import { GenericDatePipe, GenericFileSizePipe } from '@2026-p4-fe/ui';

@Component({
  imports: [GenericDatePipe, GenericFileSizePipe],
  template: `{{ createdAt() | genericDate: 'long' }} - {{ bytes() | genericFileSize }}`,
})
export class Example {}
```

Las clases también se pueden instanciar directamente (`new GenericFileSizePipe().transform(2048)`).
