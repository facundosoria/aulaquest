# generic-icon

Set de íconos 24×24 con dos estilos estándar: en apariencia `arcade` usa [pixelarticons](https://pixelarticons.com) (pixel art, MIT) y en `sober` usa [Lucide](https://lucide.dev) (trazo, ISC). Todos se dibujan **monocromos** con `currentColor`, así heredan el color y los estados (hover, focus, disabled, destructivo, `--sidebar-active`) del lugar donde se usan.

En `sober`, los íconos puramente decorativos (`trophy` `chest` `coin` `fire` `medal` `scroll`) no se renderizan. Si un ícono decorativo oculto tiene `label`, ese texto se mantiene disponible para lectores de pantalla (visualmente oculto).

## Cuándo usarlo

- Cualquier ícono del kit dentro de un botón, badge o texto.

## Alternativas

- [`generic-status-icon`](../status-icon/status-icon.md): el ícono de un tono de feedback.
- [`generic-item-icon`](../item-icon/item-icon.md): ítems del juego.

## API

| Nombre  | Tipo                          | Default |
| ------- | ----------------------------- | ------- |
| `name`  | `GenericIconName` (requerido) | —       |
| `size`  | `number`                      | `24`    |
| `label` | `string`                      | `''`    |

## Nombres

| Grupo      | Nombres                                                                                                                                                                                                                                                                                                                                                                                |
| ---------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| General    | `trophy` `chest` `trending-up` `backpack` `chat` `bell` `user` `scroll` `heart` `heart-empty` `coin` `fire` `medal` `lock` `clock` `check` `alert` `star` `video` `audio` `link` `folder` `pdf` `quiz` `upload` `search` `close` `inbox` (lista vacía) `sparkles` (corrección automática/IA) `pin` (fijar elemento)                                                                    |
| Navegación | `home` `book` `swords` `bag` `store` `map` `bot` `survey` `sliders` `key` `users` `logout` `chevron` `palette` `eye`                                                                                                                                                                                                                                                                   |
| Acciones   | `edit` `trash` `more-vertical` (menú ⋮) `grip-vertical` (asa de arrastre) `arrow-up` `arrow-down` `arrow-left` `arrow-right` `plus` `sort` (columna ordenable) `calendar` `filter` (embudo) `volume-off` (silenciar) `volume-low` `volume` `volume-high` (niveles de volumen: una, dos y tres ondas) `undo` `redo` `play` `minus` `terminal` `download` (importar o adjuntar archivos) |
| Preguntas  | `numeric` (numérica) `missing-word` (palabra faltante) `cloze` (respuestas anidadas) `calculator` (calculada) `formula` (calculada simple) `formula-choice` (calculada de opción múltiple)                                                                                                                                                                                             |
| Marcas/Red | `github` `gitlab` `bitbucket` `linkedin` `instagram` `website` `globe`                                                                                                                                                                                                                                                                                                                 |

`heart` es el corazón lleno (en `sober`, relleno) y `heart-empty` el contorno.

Con `label` vacío el ícono es decorativo (sin `role` ni `aria-label`, SVG con `aria-hidden`); con `label` expone `role="img"` y `aria-label`. En un botón sólo-ícono, el nombre accesible lo sigue aportando el botón.

```html
<generic-icon name="edit" [size]="16" /> <generic-icon name="trash" [size]="16" label="Eliminar" />
```

## Agregar un ícono

Los trazos se copian al repo (no hay dependencia en runtime). Para sumar uno:

1. Agregá el nombre a `GenericIconName` en `icon-names.ts`.
2. Agregá la fila `nombre: ['<nombre en pixelarticons>', '<nombre en Lucide>']` en `scripts/build-icons.mjs`.
3. Corré `node scripts/build-icons.mjs && npx prettier --write projects/tpi-ui/lib/icon/icon-data.ts`.

## Uso

```html
<generic-icon name="trophy" [size]="24" label="Logro" />
```

## Tamaños soportados

Los íconos pixel (arcade) están dibujados en una grilla de 24 unidades. Los trazos se ven parejos solo cuando una unidad equivale a un número entero de píxeles del dispositivo, es decir con múltiplos de 12 px (`GENERIC_ICON_CLEAN_SIZES`: 12, 24, 36, 48). 24 y 48 son siempre limpios; 12 y 36 lo son para el arte dibujado en pasos de 2 unidades (unos pocos íconos, como `key`, usan pasos de 1).

- **Cambio de comportamiento:** el `size` por defecto pasó de 20 a 24. Un `<generic-icon>` sin `size` ahora ocupa una caja de 24 px; quien necesite la anterior debe pasar `[size]="20"`.
- `size` define la **caja** del ícono (default 24) y el layout no cambia. En arcade el glifo se dibuja centrado en la caja al múltiplo de 12 más cercano (`snapPixelIconSize`: 14 y 16 → 12; 18, 20 y 28 → 24; 32 → 36), así que con tamaños intermedios la caja puede ser algo mayor o menor que el glifo.
- En `sober` los íconos de línea se escalan con libertad y no se ajustan.
- Dentro de `GenericButton` (y de `.tpi-btn`), los botones con texto usan un glifo de 12 px; `lg` y los botones solo ícono, 24 px (variables `--tpi-icon-box` / `--tpi-icon-glyph`). Los glifos pixel ya no heredan el `stroke` de los íconos de línea del botón.
