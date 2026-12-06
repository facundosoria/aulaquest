# generic-avatar

Avatar circular con imagen opcional, fallback a iniciales, badge de nivel y anillo de color.

Si no hay `src`, o si la imagen no carga, se muestran las iniciales derivadas de `name` (hasta 2 palabras, primera letra de cada una). Si `level` tiene valor, se renderiza una insignia pequeña abajo a la derecha.

## Cuándo usarlo

- Representar a una persona con foto o iniciales.

## Alternativas

- [`generic-level-badge`](../level-badge/level-badge.md): solo el nivel, sin persona.
- [`generic-cell-name`](../cell-name/cell-name.md): nombre y mail en una tabla.

## API

| Nombre  | Tipo                                                                   | Default     |
| ------- | ---------------------------------------------------------------------- | ----------- |
| `src`   | `string \| undefined`                                                  | `undefined` |
| `name`  | `string` (requerido)                                                   | —           |
| `size`  | `'xs' \| 'sm' \| 'md' \| 'lg' \| 'xl' \| '2xl'`                        | `'md'`      |
| `level` | `number \| undefined`                                                  | `undefined` |
| `ring`  | `primary \| secondary \| gold \| success \| danger \| neutral \| none` | `'none'`    |

## Tamaños

| `size` | Caja  | Uso típico                                   |
| ------ | ----- | -------------------------------------------- |
| `xs`   | 24px  | Celdas de tabla y listados densos            |
| `sm`   | 28px  | Listas compactas                             |
| `md`   | 34px  | Default; menús y cards                       |
| `lg`   | 56px  | Cabeceras de card                            |
| `xl`   | 72px  | Destacados                                   |
| `2xl`  | 112px | Foto hero del perfil, como la dibuja el mock |

En arcade las fotos se dibujan pixeladas (`image-rendering: pixelated`), salvo en `2xl`: a 112px una foto real escalada así se ve con serrucho, así que ese tamaño la suaviza también en arcade.

Las iniciales escalan con la caja: 20px en `lg` y `xl`, 32px en `2xl`.

## Uso

```html
<generic-avatar name="Tamara Leiva" size="lg" ring="gold" [level]="12" />
<generic-avatar name="Tamara Leiva" size="2xl" ring="primary" />
<generic-avatar name="Bruno Diaz" src="https://example.com/avatar.png" />
```
