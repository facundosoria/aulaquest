# generic-level-badge

Badge compacto y circular para mostrar un nivel numérico, con prefijo "Nivel". Se implementó con marcado propio (no reutiliza `<generic-badge>`) porque la forma circular distintiva no se logra limpiamente encima del badge rectangular existente sin CSS que peleara contra su forma base.

`aria-label` se genera automáticamente como `"Nivel {level}"`.

## Cuándo usarlo

> Componente de dominio TPI. Ver el [catálogo](../../README.md#componentes-de-dominio-tpi).

- Nivel numérico del alumno.

## Alternativas

- [`generic-badge`](../badge/badge.md): una etiqueta de texto.
- [`generic-avatar`](../avatar/avatar.md): la persona con su nivel.

## API

| Nombre  | Tipo                                                           | Default  |
| ------- | -------------------------------------------------------------- | -------- |
| `level` | `number` (requerido)                                           | —        |
| `size`  | `sm \| md \| lg`                                               | `'md'`   |
| `tone`  | `primary \| secondary \| gold \| success \| danger \| neutral` | `'gold'` |

## Textos y accesibilidad

Todo texto visible o leído por lectores de pantalla es configurable. Los defaults están en
español para no cambiar el render actual; una app en otro idioma debe pasar estos inputs.

| Nombre       | Tipo     | Default   |
| ------------ | -------- | --------- |
| `levelLabel` | `string` | `'Nivel'` |

## Uso

```html
<generic-level-badge [level]="7" /> <generic-level-badge [level]="12" tone="secondary" size="lg" />
```
