# Créditos: Medieval (`castle/`)

Mundo Medieval de roadmap. El fondo, las baldosas de piso y la puerta salen del pack
[_Old Dark Castle Tileset_](https://ansimuz.itch.io/) (y _Gothic Castle_ para la capa de atrás) de
**ansimuz** (Luis Zuno), pixel art de dominio público (**public domain**, uso libre también comercial;
el autor agradece el crédito, y este archivo lo da).

- `background/`: `layer-1.png` (el fondo del castillo, con ventanal y columnas) y `layer-2.png` (el piso
  de piedra, con `depth` 1 para que las plataformas apoyen en él). Salen del pack _Old Dark Castle_.
- `characters/` y `portraits/`: las criaturas del castillo (fuego, espectro, demonio y bestia azul) son
  mascotas o personajes del mismo pack de ansimuz; el jugador es el héroe gótico.
- `props/`:
  - **Del pack:** las baldosas de plataforma (`platform-top.png`, `platform-fill.png`,
    `platform-left.png`, `platform-right.png`) y la puerta del final (`finale.png`, la puerta del
    tileset a 2x, centrada en un lienzo cuadrado).
  - `platform-top-left.png` y `platform-top-right.png` son el techo del pack con el borde oscurecido.
  - **Dibujados por script** con la paleta del pack (el pack no trae cofres, barriles, escalera ni
    altar): cofre cerrado y abierto, caja, barril, tablón, botella, altar (`anchor.png`), escalera
    (`ladder.png`), tablero de piedra (`sign-board.png`) y cinta roja (`sign-ribbon.png`).
  - `pit-surface.png` y `pit-sparkle.png`: el mar animado de la isla pirata, recoloreado a agua oscura
    del foso. Son de _Treasure Hunters_ de **Pixel Frog**, bajo **CC0 (dominio público)**: no obliga a
    dar crédito, pero lo agradecemos (ver `pirate-island/CREDITS.md`).

Los armó `castle_props.py` en `C:\Users\msi\arcade-assets\scripts\` (fuera del repo).
