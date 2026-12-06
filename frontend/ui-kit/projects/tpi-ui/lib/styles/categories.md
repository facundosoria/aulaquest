# Colores por categoría (`--category-*`)

Cuatro colores de identidad para distinguir **tipos de cosas**: los tipos de evento de una línea de tiempo, las
series de un gráfico o las categorías de una leyenda. Los declara `theme.css` en el `:root` compartido, así que valen
igual en claro, oscuro, arcade, Fabio y el modo para daltonismo.

| Token          | Color     | Nombre        |
| -------------- | --------- | ------------- |
| `--category-1` | `#38bdf8` | celeste       |
| `--category-2` | `#f472b6` | rosa          |
| `--category-3` | `#a3e635` | lima          |
| `--category-4` | `#f97316` | naranja       |
| `--category-5` | `#a78bfa` | violeta       |
| `--category-6` | `#fbbf24` | ámbar         |
| `--category-7` | `#2dd4bf` | verde azulado |
| `--category-8` | `#c084fc` | púrpura       |

Asignalos en este orden y siempre al mismo concepto: si "archivos" es `--category-1` en una pantalla, que lo sea en
todas. No los uses para estados (éxito, advertencia, error): para eso están los tonos semánticos.

`--category-1` es el mismo celeste que el acento del tema oscuro arcade (`--accent-primary`, `--border-highlight`,
`--badge-text` y `--sidebar-active`). En oscuro, una marca de la categoría 1 y un elemento activo se ven del mismo
color: si conviven en la misma vista, que la marca lleve su etiqueta o su ícono.

## Cómo usarlos

Son rellenos brillantes. Sirven para marcas, mosaicos, puntos de un gráfico, segmentos y muestras de leyenda.
**Nunca para texto**: sobre blanco dan entre 1.5:1 (lima) y 2.8:1 (naranja). El texto sobre un relleno sólido usa
`--on-category`.

Para un ícono o un borde, mezclalos con `--text-primary`. Ese token cambia con el tema (oscuro en claro, claro en
oscuro), así que la misma receta se lee en los dos:

```css
.tile {
  background: color-mix(in srgb, var(--category-1) 22%, var(--bg-surface));
  color: color-mix(in srgb, var(--category-1) 35%, var(--text-primary));
  border: 1px solid color-mix(in srgb, var(--category-1) 50%, var(--text-primary));
}
```

| Par                                  | Tema   | celeste | rosa    | lima    | naranja |
| ------------------------------------ | ------ | ------- | ------- | ------- | ------- |
| Ícono al 35 % sobre su tinte al 22 % | claro  | 5.45:1  | 5.96:1  | 4.98:1  | 6.14:1  |
| Ícono al 35 % sobre su tinte al 22 % | oscuro | 8.47:1  | 8.42:1  | 8.50:1  | 8.46:1  |
| Borde al 50 % sobre `--bg-surface`   | claro  | 4.64:1  | 5.45:1  | 3.67:1  | 5.77:1  |
| Borde al 50 % sobre `--bg-surface`   | oscuro | 11.66:1 | 10.54:1 | 13.83:1 | 10.17:1 |

`category-contrast.spec.ts` recalcula estos pares desde `theme.css` y falla si un ícono baja de 4.5:1 o un borde de
3:1, en arcade y Fabio, claro y oscuro. Mezclá siempre con el token: con un color de texto fijo (por ejemplo el
oscuro del tema claro), en el tema oscuro el borde baja a 3.6–6.2:1.

**Marcas chicas**: el relleno solo no separa la marca del fondo (lima da 1.5:1 sobre blanco). En puntos y muestras de
leyenda sumá un anillo de 1 px con la mezcla del borde.

Acompañá cada categoría con una etiqueta o un ícono (una leyenda, el nombre en la fila): el color identifica, pero
no puede ser la única forma de saber qué es.

## Daltonismo

Medido con la simulación de Machado (2009), severidad 1, y CIEDE2000, la métrica de la auditoría del frontend:

| Visión       | Par más cercano entre categorías | CIEDE2000 |
| ------------ | -------------------------------- | --------- |
| Normal       | rosa y naranja                   | 39.1      |
| Protanopia   | celeste y rosa                   | 13.6      |
| Deuteranopia | lima y naranja                   | 11.4      |
| Tritanopia   | rosa y naranja                   | 8.6       |

Entre sí, las cuatro se distinguen con los tres tipos de daltonismo, aunque con tritanopia rosa y naranja quedan
cerca. El cuarto color es naranja y no ámbar: ámbar y lima daban 1.9 con deuteranopia.

**Límite con el modo para daltonismo.** Las categorías no cambian con `data-vision="colorblind"` a propósito: una
categoría tiene que verse igual en toda la app. Ese modo sí cambia éxito y peligro, y en oscuro tres categorías
quedan cerca de ellos:

| Categoría | Tono del modo para daltonismo (oscuro) | CIEDE2000 | Visión       |
| --------- | -------------------------------------- | --------- | ------------ |
| rosa      | éxito `#2dd4bf`                        | 4.5       | deuteranopia |
| naranja   | peligro `#e05a6d`                      | 4.2       | tritanopia   |
| celeste   | éxito `#2dd4bf`                        | 5.6       | tritanopia   |
| rosa      | peligro `#e05a6d`                      | 9.5       | tritanopia   |

En claro el par más cercano es rosa contra éxito `#0f7f80` (14.4, protanopia). Con estos valores, una marca de
categoría al lado de un éxito o un peligro no se separa solo por color: no muestres categorías y estados con la misma
forma en la misma vista, y que los dos lleven su etiqueta o su ícono.

## Gráficos

`GenericChart` todavía arma la paleta de sus series con los acentos del tema (`chart.ts`). Pasarla a `--category-*`
cambia lo que dibuja un componente publicado, así que va en un PR aparte.
