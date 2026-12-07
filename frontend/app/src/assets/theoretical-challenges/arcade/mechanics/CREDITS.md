# Créditos: mecánicas del arcade (calculadora y máquina de escribir)

Arte de las respuestas del modo arcade: la máquina de escribir de las preguntas SHORT_ANSWER.

## `typewriter/`: máquina de escribir

- Dibujada por script en Python (Pillow), en el repo del grupo: `C:\Users\msi\arcade-assets\mechanics\typewriter\typewriter.py`.
- No sale nada de packs de terceros: son dibujos propios del el equipo del módulo, sin licencia externa.
- Lienzo de 112×88 px; el front la escala ×3 con `image-rendering: pixelated`.
- Una carpeta por skin (`classic/`, `wood/`, `chrome/`, `jade/`), con la misma lista de archivos:
  `body.png` (cuerpo), `paper.png` (hoja), `carriage.png` y `carriage-lever-down.png` (carro, con la palanca bajada),
  `typebar-1.png` a `typebar-3.png` y `typebar-1r.png` a `typebar-3r.png` (barras de tipos, espejadas para el otro lado),
  `key-pressed.png` (tecla hundida, 7×7) y `keys.json` (posición de cada tecla, por fila).

## `calculator/`: calculadora

- Sin imágenes: la calculadora es SVG y CSS dibujados en el componente (`ui/arcade-mechanics/calculator-pad`).
- Las carcasas (plástico, madera, cromo) son colores y patrones propios.
- El visor de 7 segmentos son rectángulos propios, sin fuente de terceros.

## `desk/`: muebles de la escena (máquina de escribir y calculadora)

- Dibujados por script en Python (Pillow), en el repo del grupo: `C:\Users\msi\arcade-assets\mechanics\desk\desk.py`.
- Arte propio del el equipo del módulo, sin packs de terceros ni licencia externa.
- Una carpeta por carcasa: `classic/`, `jade/`, `wood/` y `chrome/` para la máquina de escribir (`desk-typewriter.png`, 34×30 px),
  y `plastic/`, `wood/` y `chrome/` para la calculadora (`desk-calculator.png`, 24×30 px).
- `*-done.png` es la versión con la respuesta dada. Son píxeles de arte: la escena los escala con su tamaño de píxel.

## `lectern/`: atril del escriba (respuesta abierta, OPEN_ANSWER)

- Arte propio generado con `lectern.py` (Pillow), en el repo del grupo: `C:\Users\msi\arcade-assets\mechanics\lectern\lectern.py`.
- Sin packs de terceros ni licencia externa.
- Una carpeta por skin (`classic/`, `wood/`, `chrome/`, `jade/`), con la misma lista de archivos:
  `lectern.png` y `lectern-answered.png` (atril de 24×30 px, abierto y lacrado), `parchment.png` (hoja de 224×160 px, con el centro liso para el texto),
  `quill.png` (pluma de 16×16 px), `seal.png` y `seal-pressed.png` (sello de 24×24 px).
