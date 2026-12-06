# Créditos: Nieve (`snow/`)

Mundo Nieve de roadmap. El fondo y los personajes salen del pack
[_Snowy Summits_](https://craftpix.net/freebies/) de **CraftPix** (pixel art, licencia **OGA-BY 3.0**:
hay que dar crédito, y este archivo lo da).

- `background/`: cinco capas de _Snowy Summits_ (`Plan 5` a `Plan 1`). `layer-5.png` (el piso) es
  `Plan 1` con una franja de nieve firme dibujada encima en `GROUND`, porque la nieve ondulada del
  pack deja huecos.
- `characters/` y `portraits/`: el pingüino, el hombre de nieve y el yeti son mascotas del mundo
  (`pets/`, dibujadas para este proyecto). El jugador por defecto es el pingüino.
- `props/` (**dibujados por script**, no salen del pack): cofre cerrado y abierto, caja, barril,
  tablón, botella, cristal de hielo (altar), escalera, baldosas de plataforma (techo, relleno,
  esquinas y paredes), cartel (`sign-board.png` y `sign-ribbon.png`) e iglú final (`finale.png`).
  La paleta es la de _Snowy Summits_.
- `props/pit-surface.png` y `props/pit-sparkle.png`: el mar animado de la isla pirata, recoloreado a
  hielo. Son de _Treasure Hunters_ de **Pixel Frog**, bajo **CC0 (dominio público)**: no obliga a dar
  crédito, pero lo agradecemos (ver `pirate-island/CREDITS.md`).

Los armó `snow_scene.py` (fondo y personajes) y `snow_props.py` (utilería, final y pozo) en
`C:\Users\msi\arcade-assets\scripts\` (fuera del repo).

Se descartó el pack _2D Snow Platformer_ de Tio Aimar (CC0): sus piezas son vectoriales planas, no
pixel art, y no combinan con el resto del mundo.
