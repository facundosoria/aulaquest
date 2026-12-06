# generic-survey

Encuesta genérica: opción única, múltiple, rating y texto libre.

## Cuándo usarlo

- Encuesta de varias preguntas.

## Alternativas

- [`generic-multiple-choice`](../multiple-choice/multiple-choice.md): una sola pregunta tipo quiz.

## API

| Nombre      | Tipo                  | Default      |
| ----------- | --------------------- | ------------ |
| `title`     | `string`              | `'Encuesta'` |
| `questions` | `SurveyQuestion[]`    | `[]`         |
| `value`     | `SurveyValue` (model) | `{}`         |
| `submitted` | output `SurveyValue`  | —            |

## Textos y accesibilidad

Todo texto visible o leído por lectores de pantalla es configurable. Los defaults están en
español para no cambiar el render actual; una app en otro idioma debe pasar estos inputs.

| Nombre        | Tipo     | Default    |
| ------------- | -------- | ---------- |
| `submitLabel` | `string` | `'Enviar'` |

## Uso

```html
<generic-survey
  title="Feedback de la unidad"
  [questions]="questions"
  [(value)]="answers"
  (submitted)="save($event)"
/>
```
