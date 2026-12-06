/**
 * Expected Markdown of feature 15.20 of the real Docs export (`manual-test-alumno-export.zip`):
 * lines 1282 to 1334 of `contracts/examples/manual-test-alumno.canonical.md` (1335 is the blank line
 * before the next feature), joined with LF and without a trailing newline.
 */
export const MANUAL_15_20_CANONICAL: string = [
  '## 15.20 Ajustar la apariencia de la plataforma: estilo, tema, idioma y accesibilidad',
  '',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '### 1. Lógica del Sistema y Reglas de Negocio',
  '',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '- **Propósito y Concepto:** Podés adaptar cómo se ve la plataforma: el estilo de la experiencia, el tema claro u oscuro, el idioma, el color de acento y dos modos de accesibilidad visual.',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '- **Condiciones Previas:** Tener la sesión iniciada.',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '- **Reglas y Límites Operativos:**',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '  - Estas preferencias se guardan en el navegador que estás usando. En otro dispositivo o navegador tenés que elegirlas de nuevo.',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '  - El color se define con un código hexadecimal de 6 caracteres (0-9, A-F).',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '  - Con el estilo «Sobrio» o con el «Modo daltonismo» activo, se usa la paleta propia de ese modo. Tu color queda guardado y vuelve cuando lo desactivás.',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '- **Fórmulas o Criterios de Cálculo:**',
  '  - **Modo daltonismo:** cambia el verde y el rojo de los estados por colores que se distinguen con cualquier tipo de daltonismo.',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '  - **Modo dislexia:** cambia todos los textos a la fuente OpenDyslexic. Se descarga solo cuando la activás.',
  '',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '### 2. Ubicación en la Interfaz',
  '',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '- **Ruta de Navegación Exacta:** Menú de tu cuenta › «Mi perfil» › pestaña «Apariencia y color». El menú de tu cuenta también permite cambiar el estilo, el tema y el idioma.',
  '',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  'Abrí el menú de tu cuenta (arriba a la derecha) y tocá «Mi perfil».',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '![Menú de tu cuenta abierto con «Mi perfil» resaltado](img/001.webp "zona: 76.8 13.6 20.8 5.9")',
  '',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  'Entrá a la pestaña «Apariencia y color».',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '![Pestañas de Mi perfil con «Apariencia y color» resaltada](img/002.webp "zona: 48.9 49 12.6 7.2")',
  '',
  '### 3. Procedimiento Paso a Paso',
  '',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '1. En «Estilo de experiencia», elegí «Arcade» o «Sobrio».',
  '   ![Opciones Arcade y Sobrio resaltadas](img/003.webp "zona: 20.5 49.4 18.6 8.6")',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '2. En «Tema visual», elegí «Oscuro» o «Claro».',
  '   ![Opciones Oscuro y Claro resaltadas](img/004.webp "zona: 39.1 49.4 18.6 8.6")',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '3. En «Idioma», elegí el idioma de la plataforma.',
  '   ![Selector de idioma resaltado](img/005.webp "zona: 57.7 49.4 18.6 8.6")',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '4. Si lo necesitás, activá «Modo daltonismo» o «Modo dislexia».',
  '   ![Interruptores Modo daltonismo y Modo dislexia resaltados](img/006.webp "zona: 76.3 50.6 12.5 6.2; 20.5 57.6 10.9 6.2")',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '5. Elegí un color en «Paletas recomendadas», o usá el «Selector libre» o el «Código hexadecimal de color».',
  '   ![Paletas recomendadas y selector libre de color resaltados](img/007.webp "zona: 19.3 65.7 38.5 29.2; 57.6 65.7 38.5 29.2")',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '6. Revisá la «Previsualización de zonas clave» (botón, menú lateral y foco).',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '   ![Previsualización de zonas clave resaltada](img/008.webp "zona: 19.3 84.6 38.5 10.3")',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '7. Tocá «Guardar». Para volver al color del tema, tocá «Restablecer».',
  '   ![Botones Restablecer y Guardar resaltados](img/009.webp "zona: 81.7 88.5 13.8 5.3")',
  '',
  '### 4. Resultado Esperado y Estados del Sistema',
  '',
  '- **Respuesta Visual Inmediata:** El cambio se ve al instante. Al guardar el color aparece «Color guardado», y al restablecerlo, «Color restablecido al del tema».',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '- **Transición de Estados:** Solo cambia tu vista en este navegador. Los demás no ven tus preferencias.',
  '',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '### 5. Errores Comunes, Límites y Reversibilidad',
  '',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '- **Resolución de Errores Frecuentes:**',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '  - «El código tiene que tener 6 caracteres hexadecimales (0-9, A-F).»: corregí el código de color.',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '  - Si en otro dispositivo no ves tus preferencias, elegilas de nuevo ahí.',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '- **Límites de Capacidad:** Las preferencias valen por navegador.',
  // i18n-exempt: expected Markdown of the Docs export (test data)
  '- **Reversibilidad:** Podés cambiar cualquier opción cuando quieras. «Restablecer» vuelve al color original del tema.',
].join('\n');
