# Créditos: Mundo plataforma (`cliffs/`)

Mundo plataforma de roadmap. Las piezas salen de tres fuentes, todas de Luis Zuno (@ansimuz) o de
Pixel Frog, bajo **CC0 (dominio público)**: no obligan a dar crédito, pero lo agradecemos.

- [_Magic Cliffs Environment_](https://opengameart.org/content/magic-cliffs-environment), de ansimuz:
  cielo, mar, nubes, isla lejana, el piso y el tileset de terreno.
- [_Sunny Land_](https://opengameart.org/content/sunny-land-2d-pixel-art-pack), de ansimuz: la rana, el
  águila, la zarigüeya y el zorro (personajes), y la paleta de madera de las cajas.
- [_Treasure Hunters_](https://pixelfrog-assets.itch.io/treasure-hunters), de Pixel Frog: el mar
  animado del pozo (`pit-surface.png` y `pit-sparkle.png`), recoloreado con la paleta del mar de los
  acantilados.

## `background/`

- `layer-1.png`: el cielo y el mar de _Magic Cliffs_, repetidos.
- `layer-2.png`: las nubes de _Magic Cliffs_.
- `layer-3.png`: la isla lejana de _Magic Cliffs_.
- `layer-4.png`: el pasto y la roca del primer acantilado de la vista previa de _Magic Cliffs_, repetidos
  como piso.

## `characters/` y `portraits/`

- NPC 1: la rana de _Sunny Land_. NPC 2: el águila de _Sunny Land_. NPC 3: la zarigüeya de _Sunny Land_.
- Jugador: el zorro de _Sunny Land_, mirando a la derecha. Los retratos son el primer cuadro de cada
  personaje, ampliado sin suavizar.

## `props/`

- **Del pack _Magic Cliffs_** (recortadas del tileset y ampliadas ×2, `Image.NEAREST`): el pasto del techo
  (`platform-top.png`), la roca oscura del relleno (`platform-fill.png`), la pared de piedra marrón de los
  costados (`platform-left.png`, `platform-right.png`) y sus esquinas (`platform-top-left.png`,
  `platform-top-right.png`).
- **Del mar de _Treasure Hunters_** (recoloreado con la paleta del pozo): `pit-surface.png` y
  `pit-sparkle.png`.
- **Dibujados a mano** con las paletas de _Magic Cliffs_ (roca, pasto, cristal) y de _Sunny Land_ (madera):
  cofre cerrado y abierto, tablón, pergamino (botella), altar, caja, barril, escalera (`ladder.png`),
  tablero de piedra del cartel (`sign-board.png`), cinta del título (`sign-ribbon.png`). No hay copia de piezas del pack en estos dibujos.
- **El buzón del final** (`finale.png`, apagado, y `finale-lit.png`, con la ranura encendida) lo generó
  ChatGPT (imagen generada por IA) a partir de la descripción del equipo; se recortó, se bajó a la grilla
  del juego (1 px de arte = 1 px del fondo de 304 px) y se redujo la paleta a 40 colores. Los originales
  de 1254 px están en `C:\Users\msi\arcade-assets\originals\` (fuera del repo).

Los armó `cliffs_props.py` en `C:\Users\msi\arcade-assets\scripts\` (fuera del repo). Las escenas de
los personajes las arma `cliffs_assets.py` en la misma carpeta.
