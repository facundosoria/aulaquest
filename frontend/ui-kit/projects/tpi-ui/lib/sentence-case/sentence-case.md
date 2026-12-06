# sentenceCase

Pipe que normaliza un texto de presentación a mayúscula inicial de oración.

Recorta los espacios de los extremos, pasa **todo** el texto a minúsculas con el locale `es` y capitaliza la primera letra de cada oración: al inicio, después de `.`, `!`, `?`, `…` (aunque no haya un espacio) o de un salto de línea, y después de `¿` o `¡`.

## Cuándo usarlo

- Normalizar textos de presentación que llegan en mayúsculas o con mayúsculas inconsistentes.

No lo uses con:

- Identificadores, código, URLs o contenido escrito por personas.
- Siglas o nombres propios, porque pierden sus mayúsculas: `'Usar la API de GitHub'` se convierte en `'Usar la api de github'`.
- Nombres de archivo, versiones o abreviaturas, porque cada punto cuenta como fin de oración: `'archivo.pdf'` se convierte en `'Archivo.Pdf'`, `'versión 2.0.rc1'` en `'Versión 2.0.Rc1'` y `'el dr. pérez'` en `'El dr. Pérez'`.

## Alternativas

- `TitleCasePipe` de `@angular/common`: capitaliza cada palabra en lugar de cada oración.

## API

| Entrada                       | Salida   |
| ----------------------------- | -------- |
| `string \| null \| undefined` | `string` |

`null`, `undefined` y los textos vacíos o con solo espacios devuelven `''`.

## Uso

```ts
import { SentenceCasePipe } from '@2026-p4-fe/ui';

@Component({
  imports: [SentenceCasePipe],
  template: `{{ label | sentenceCase }}`,
})
export class Example {
  readonly label = input('HOLA MUNDO. ¿CÓMO ESTÁS?'); // Hola mundo. ¿Cómo estás?
}
```
