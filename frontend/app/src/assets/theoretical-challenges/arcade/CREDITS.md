# Arte del modo arcade (HU74)

Cada escenario vive en su carpeta, con las mismas subcarpetas: `background/` (capas del fondo, de
atrás hacia adelante), `characters/` (hojas de animación) y `portraits/` (retratos del diálogo).

> Desde el 08/10 cada mundo tiene además su `<carpeta>/CREDITS.md` con la utilería, las baldosas,
> el cartel, el final y el pozo (`props/`): qué salió de cada pack, qué se dibujó por script y con qué licencia.

## `forest/`: bosque

Freebies de [CraftPix.net](https://craftpix.net/file-licenses/): se pueden usar y modificar en el
proyecto, sin atribución obligatoria, pero **no redistribuir los archivos sueltos**. No copiar esta
carpeta fuera del repo.

- `background/`: _Forest and Trees Free Pixel Backgrounds_, set 6 (capas 1 a 4).
- `characters/`: _Free Villagers Sprite Sheets Pixel Art_ (cuadros de 48×48; quieto 4, caminar 6).
- `portraits/`: _Free Medieval NPC Avatars Pixel Pack for Dialogue_ (`Talk.png` de NPC_1 a NPC_4).

## `castle/`: castillo

[_Gothicvania Patreon's Collection_](https://opengameart.org/node/97291), de Luis Zuno
(@ansimuz). **Dominio público (CC0)**: no tiene restricciones; el crédito no es obligatorio, pero
lo dejamos igual.

- `background/layer-1.png`: _Old Dark Castle_, el fondo del interior.
- `background/layer-2.png`: el piso del mismo pack, recortado de su vista previa y repetido.
- `background/door.png`: la puerta del tileset de _Old Dark Castle_.
- `characters/`: _Ghost_, _Fire Skull_, _Hell Beast_ y _Nightmare_ (NPC 1 a 4) y _Gothic Hero_
  (el jugador), reacomodados en cuadros de 128×128 apoyados en el piso, para que todas las hojas
  se animen igual.
- `portraits/`: el primer cuadro de cada criatura, ampliado sin suavizar.

## `cemetery/`: cementerio (mundo Cementerio de roadmap)

[_Gothicvania Cemetery_](https://opengameart.org/content/gothicvania-cemetery-pack), de Luis Zuno
(@ansimuz). **Dominio público (CC0)**: el crédito no es obligatorio, pero lo dejamos igual.

- `background/layer-1.png` a `layer-3.png`: el cielo con la luna, las montañas y la colina de
  tumbas, tal cual vienen (son repetibles).
- `background/layer-4.png`: el piso, armado con la franja de pasto del tileset, más tumbas, árboles
  y la estatua de los objetos sueltos.
- `characters/`: el fantasma con halo, el esqueleto vestido, el _hell gato_ y el fantasma (NPC 1 a
  4), y el héroe (el jugador), reacomodados en cuadros de 96×96 apoyados en el piso.
- `portraits/`: el primer cuadro de cada uno, ampliado sin suavizar.

Lo arma `C:\Users\msi\arcade-assets\scripts\cemetery_assets.py` (fuera del repo).

## `cyberpunk/`: ciudad cyberpunk

[_Warped City_](https://opengameart.org/content/warped-city) y
[_Warped City 2_](https://opengameart.org/content/warped-city-2), de Luis Zuno (@ansimuz).
**Dominio público (CC0)**. La música de los packs (de Pascal Belisle) pide crédito, pero no la
usamos.

- `background/layer-1.png` a `layer-3.png`: cielo, ciudad lejana y edificios cercanos de _Warped City_.
- `background/layer-4.png`: la cornisa de una azotea del nivel de demostración de _Warped City_,
  repetida como piso.
- `background/door.png`: la puerta verde del tileset de _Warped City_.
- `characters/`: el dron de _Warped City_ (NPC 1), el policía y la torreta-huevo de _Warped City 2_
  (NPC 2 y 3), una terminal armada con el monitor con cara sobre una caja de control (NPC 4), y la
  jugadora de _Warped City_. Todo reacomodado en cuadros de 96×96 apoyados en el piso.
- `portraits/`: el primer cuadro de cada personaje, ampliado sin suavizar.

## `cliffs/`: acantilados

[_Magic Cliffs Environment_](https://opengameart.org/content/magic-cliffs-environment) y
[_Sunny Land_](https://opengameart.org/content/sunny-land-2d-pixel-art-pack), de Luis Zuno
(@ansimuz). **Dominio público (CC0)**. La música de _Sunny Land_ pide crédito, pero no la usamos.

- `background/layer-1.png`: el cielo y el mar de _Magic Cliffs_, repetidos.
- `background/layer-2.png` y `layer-3.png`: las nubes y la isla lejana de _Magic Cliffs_.
- `background/layer-4.png`: el pasto y la roca del primer acantilado de la vista previa de _Magic
  Cliffs_, repetidos como piso.
- `characters/`: la rana, el águila y la zarigüeya de _Sunny Land_ (NPC 1 a 3) y el zorro (el
  jugador), reacomodados en cuadros de 48×48 apoyados en el piso.
- `portraits/`: el primer cuadro de cada animal, ampliado sin suavizar.

## `snow/`: montañas nevadas (mundo Nieve de roadmap)

[_Snowy Summits Pixel Art Winter Background_](https://opengameart.org/node/169104), de CraftPix.net.
**OGA-BY 3.0**: se puede usar, modificar y redistribuir, **dando crédito** a CraftPix.net.

- `background/layer-1.png` a `layer-5.png`: las cinco capas del pack (`Plan 5` a `Plan 1`), del cielo
  a la nieve de adelante; sobre esta última, una franja de nieve firme dibujada por el grupo como piso.
- `characters/`: el pingüino, el hombre de nieve y el yeti (NPC 1 a 3), que son mascotas de este mundo
  (ver `pets/`), dados vuelta para mirar al jugador y ampliados para que cada píxel de mascota valga 4
  del fondo, en cuadros de 112×112. El jugador sin mascota es el pingüino, mirando a la derecha.
- `portraits/`: el primer cuadro de cada uno, ampliado sin suavizar.

## `lava/`: caverna de lava (mundo Infierno de roadmap)

El _lava-background_ de la
[_Sideview Fantasy Patreon Collection_](https://opengameart.org/content/sideview-fantasy-patreon-collection),
de Luis Zuno (@ansimuz). **Dominio público (CC0)**.

- `background/layer-1.png`: la caverna, tal cual viene.
- `background/layer-2.png`: la columna de roca del medio, sola, para la capa intermedia.
- `background/layer-3.png`: el piso, con la franja de lava del pack repetida a lo ancho.
- `characters/`: el demonio y el demonio volador (NPC 1 y 3, mascotas de este mundo, ver `pets/`,
  dados vuelta y a 3 píxeles de fondo por píxel de mascota), el _hell hound_ y la _hell beast_ (NPC 2
  y 4) de la [_Gothicvania Patreon's Collection_](https://opengameart.org/content/gothicvania-patreons-collection)
  (CC0), y el héroe gótico de la misma colección (el jugador), en cuadros de 96×96 apoyados en el piso.
- `portraits/`: el primer cuadro de cada uno, ampliado sin suavizar.

## `space/`: cubierta espacial (mundo Espacio de roadmap)

[_Space Background_](https://opengameart.org/content/space-background-3), de Luis Zuno (@ansimuz).
**Dominio público (CC0)**: no obliga a dar crédito.

- `background/layer-1.png` a `layer-4.png`: el cielo, las estrellas, los planetas lejanos y, sueltos en
  una capa más ancha, el planeta grande y el planeta con anillo, tal cual vienen en el pack.
- `background/layer-5.png`: el piso, una cubierta de estación dibujada por el grupo (el pack no trae piso).
- `characters/`: el alien y el alien volador (NPC 1 y 2, mascotas de este mundo, ver `pets/`) y el drone
  (NPC 3, mascota de la galería), dados vuelta para mirar al jugador y a 2 píxeles de fondo por píxel
  de mascota, en cuadros de 64×64. El jugador sin mascota es el alien, mirando a la derecha.
- `portraits/`: el primer cuadro de cada uno, ampliado sin suavizar.

## `wild-west/`: cañón del desierto (mundo Lejano Oeste de roadmap)

[_Strange Cowboy Platformer Kit_](https://fageltomten.itch.io/strange-cowboy-platformer), de FagelTomten
(itch.io). **Licencia propia del autor**: gratis para proyectos personales y comerciales, se puede
modificar, **no se puede redistribuir el pack tal cual** y el crédito no es obligatorio pero se
agradece. Solo se usan las imágenes ya armadas para esta escena, no el pack completo.

- `background/layer-1.png` a `layer-6.png`: las seis capas del fondo paralaje del pack, tal cual
  (cielo, nubes y mesas).
- `background/layer-7.png`: el piso, armado por el grupo con los tiles de tierra del pack.
- `characters/`: el hombre cactus (NPC 1, mascota de este mundo, ver `pets/`, dado vuelta y a 2
  píxeles de fondo por píxel de mascota), y los enemigos del sombrero grande y de las púas (NPC 2 y 3)
  del pack. El jugador sin mascota es el vaquero del pack. Cuadros de 64×64.
- `portraits/`: el primer cuadro de cada uno, ampliado sin suavizar.

## `pirate-island/`: costa rocosa (mundo Isla pirata de roadmap)

Todo **dominio público (CC0)**: no obliga a dar crédito.

- `background/`: el _Rocky Beach_ de la
  [_Sideview Fantasy Patreon Collection_](https://opengameart.org/content/sideview-fantasy-patreon-collection),
  de Luis Zuno (@ansimuz). `layer-1.png` es el cielo y el mar, `layer-2.png` las montañas lejanas,
  `layer-3.png` el arco de roca (recortado de su ejemplo de tiles) y `layer-4.png` el piso, la franja de
  roca con el mar debajo repetida a lo ancho.
- `characters/`: los tres piratas (NPC 1 a 3) de
  [_3 Pirates Pixelart Animations_](https://opengameart.org/content/3-pirates-pixelart-animations), dados
  vuelta para mirar al jugador; el loro esqueleto (NPC 4) de
  [_Pixelart Animated Skeletons_](https://opengameart.org/content/pixelart-animated-skeletons); y, como
  jugador sin mascota, el pirata de
  [_Classic Pirate Captain Animated_](https://opengameart.org/content/classic-pirate-captain-animated),
  ampliado x2 sin suavizar. El mundo no tiene mascotas. Cuadros de 80×80.
- `portraits/`: el primer cuadro de cada uno, ampliado sin suavizar.

## `japan/`: pueblo japonés (mundo Japón de roadmap)

- `background/`: [_Tiny Pixel Japan Parallax Background_](https://lyniadesign.itch.io/tiny-pixel-japan-parallax-background),
  de LyniaDesign (itch.io). **Licencia propia del autor**: uso comercial y no comercial, se puede
  modificar, **no se puede revender ni redistribuir el pack (ni modificado)**, y el crédito no es
  obligatorio pero se agradece. Solo se usan las imágenes ya armadas para esta escena. `layer-1.png`
  es el cielo, `layer-2.png` las nubes, `layer-3.png` las montañas con el Fuji, `layer-4.png` las lomas
  de adelante, `layer-5.png` los arbustos de sakura con los santuarios, `layer-6.png` la casa y
  `layer-7.png` el piso con el pasto. Quedó afuera la capa de cerezos grandes, que tapaba el resto.
- `characters/`: el ninja (NPC 1, mascota de este mundo, ver `pets/`, dado vuelta y a 2 píxeles de
  fondo por píxel de mascota; también es el jugador sin mascota); el samurái (NPC 2) de
  [_Samurai Animated_](https://opengameart.org/content/samurai-animated), ampliado x2; y el ashigaru
  (NPC 3, un solo cuadro) de
  [_My random Japanese pixel art_](https://opengameart.org/content/my-random-japanese-pixel-art). Los
  dos de OpenGameArt son **dominio público (CC0)**. Cuadros de 80×80.
- `portraits/`: el primer cuadro de cada uno, ampliado sin suavizar.

## `zombie/`: pueblo en ruinas (mundo Apocalipsis zombie de roadmap)

Todo **dominio público (CC0)**: no obliga a dar crédito.

- `background/`: el _Gothic Horror_ de la
  [_Gothicvania Patreon's Collection_](https://opengameart.org/content/gothicvania-patreons-collection),
  de Luis Zuno (@ansimuz). `layer-1.png` es el cielo, `layer-2.png` el pueblo del fondo, `layer-3.png`
  la fachada y el edificio derrumbado (recortados de su tileset, sueltos en una capa más ancha) y
  `layer-4.png` el piso, la plataforma del tileset repetida a lo ancho.
- `characters/`: el zombie (NPC 1, mascota de este mundo, ver `pets/`, dado vuelta y a 2 píxeles de
  fondo por píxel de mascota) y, del [_Zombie Character Pack_](https://opengameart.org/content/zombie-character-pack),
  el policía zombie, el zombie viejo y la civil asustada (NPC 2 a 4). El jugador sin mascota es la
  heroína del mismo pack, apuntando a la derecha. Cuadros de 64×64.
- `portraits/`: el primer cuadro de cada uno, ampliado sin suavizar.

## `pyramids/`: desierto con pirámides (mundo Pirámides de roadmap)

- `background/`: [_Pixel Art Desert Background_](https://lil-cthulhu.itch.io/pixel-art-desert-background),
  de Lil Cthulhu (itch.io), ampliado x2 sin suavizar. **Licencia propia del autor**: uso comercial y
  no comercial, se puede modificar, **no se puede vender ni redistribuir el pack**, y el crédito no es
  obligatorio pero se agradece. `layer-1.png` es el cielo, `layer-2.png` el sol, `layer-3.png` las
  nubes, `layer-5.png` las dunas lejanas y `layer-6.png` las medias. Las pirámides (`layer-4.png`) y
  el piso de arena (`layer-7.png`) los dibujó el grupo con el script: el pack no trae ninguno de los dos.
- `characters/`: la momia y el gato (NPC 1 y 3, mascotas de este mundo, ver `pets/`, dados vuelta y a 3
  píxeles de fondo por píxel de mascota) y el egipcio (NPC 2 y jugador sin mascota) de
  [_Egyptian RPG_](https://opengameart.org/content/egyptian-rpg), **dominio público (CC0)**, ampliado
  x3. Cuadros de 80×80.
- `portraits/`: el primer cuadro de cada uno, ampliado sin suavizar.

Las arman `snow_scene.py`, `lava_scene.py`, `space_scene.py`, `wildwest_scene.py`, `pirate_scene.py`, `japan_scene.py`, `zombie_scene.py` y `pyramids_scene.py` en `C:\Users\mosco\arcade-assets\scripts\` (fuera del repo).

## `boss/`: el jefe final

El demonio (_demon_) de la [_Gothicvania Patreon's Collection_](https://opengameart.org/node/97291),
de Luis Zuno (@ansimuz). **Dominio público (CC0)**. `demon-idle.png` (6 cuadros) y
`demon-attack.png` (11 cuadros), reacomodados en cuadros de 240×192 apoyados en el piso.

## `pets/`: las mascotas de roadmap

Las mascotas son de roadmap (Hoja de ruta), que las muestra en 3D. Acá usamos un equivalente en pixel art
2D de cada una, del mismo tamaño de cuadro que el resto (48×48).

- `chicken-idle.png` y `chicken-walk.png` (4 cuadros cada una):
  [_Pixel-Art Animated Chicken_](https://grayger26.itch.io/animated-pixel-chicken), de Grayger.
  **Licencia propia del autor**, no Creative Commons: se puede usar gratis en proyectos libres y
  comerciales y modificar; el crédito no es obligatorio. Los cuadros originales de 16×16 están
  ampliados al doble y centrados en cuadros de 48×48. La eligió el grupo entre 18 opciones.
- `owl-*`, `bat-*` y `drone-*` (búho, murciélago y dron; 4 cuadros cada una):
  dibujadas por el grupo imitando a la gallina, con su paleta, su contorno y su tamaño de 16 px, porque
  Grayger no tiene esas tres. Son nuestras: no tienen licencia de terceros.
- `fox-*`, `penguin-*`, `demon-*`, `flying_demon-*`, `snowman-*`, `yeti-*`, `cactus_man-*`, `alien-*`,
  `flying_alien-*`, `ninja-*`, `zombie-*`, `mummy-*`, `cat-*` y `dragon-*` (las mascotas de cada mundo
  de la planilla de roadmap del 05/10; 4 cuadros cada una): dibujadas por el grupo de la misma forma, de
  perfil y mirando a la derecha. El grupo eligió ese camino el 06/10 frente a renders de modelos 3D de
  poly.pizza. Son nuestras: no tienen licencia de terceros.
- `ghost-*` (fantasma, 4 cuadros cada una): dibujado por el grupo de la misma forma, a partir de
  [_Ghost Skull_](https://poly.pizza/m/TX8r9WBXpe), de Quaternius (**CC0**), que es el fantasma que usa
  roadmap, con sus colores: cuerpo celeste, máscara de calavera gris y ojos verdes. Va de tres cuartos
  porque de perfil la calavera no se ve.
