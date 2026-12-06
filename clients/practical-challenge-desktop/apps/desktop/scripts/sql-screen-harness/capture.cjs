// Saca capturas PNG reproducibles de la pantalla SQL con el Electron ya instalado (sin dependencias nuevas).
// Uso: npx electron apps/desktop/scripts/sql-screen-harness/capture.cjs <etiqueta> [estado,estado...] [tamaño,...]
// Escribe en .screenshots/<etiqueta>/<ancho>x<alto>/<apariencia>/<estado>.png (carpeta ignorada por git).
const { app, BrowserWindow } = require('electron');
const { mkdirSync, writeFileSync } = require('node:fs');
const { join } = require('node:path');

const root = join(__dirname, '..', '..', '..', '..');
const label = process.argv[2] ?? 'after';
const only = (process.argv[3] ?? '').split(',').filter(Boolean);
const SIZES = (process.argv[4] ?? '1280x720,1366x768,1920x1080').split(',');
const APPEARANCES = ['arcade', 'sober'];

app.disableHardwareAcceleration();
app.whenReady().then(async () => {
  const win = new BrowserWindow({
    show: true,
    x: -6000,
    y: 0,
    focusable: false,
    useContentSize: true,
    width: 1280,
    height: 720,
    webPreferences: {
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
      // Una ventana oculta no repinta si se la estrangula: sin esto la captura sale con el cuadro anterior.
      backgroundThrottling: false,
    },
  });
  win.webContents.on('console-message', (event) => {
    if (event.level === 'error' || event.level === 'warning')
      console.error(`[page] ${event.message}`);
  });
  await win.loadFile(join(root, '.screenshots', 'harness', 'index.html'));
  const states = await win.webContents.executeJavaScript('window.__harness.states');
  const written = [];
  for (const size of SIZES) {
    const [w, h] = size.split('x').map(Number);
    win.setContentSize(w, h);
    for (const appearance of APPEARANCES) {
      for (const state of states) {
        if (only.length > 0 && !only.includes(state.id)) continue;
        try {
          await Promise.race([
            win.webContents.executeJavaScript(
              `window.__harness.show(${JSON.stringify(state.id)}, ${JSON.stringify(appearance)})`,
            ),
            new Promise((_, fail) => setTimeout(() => fail(new Error('timeout')), 10000)),
          ]);
        } catch (error) {
          console.error(`state ${state.id}: ${error.message}`);
        }
        // Dos cuadros de animación: el DOM ya está pintado cuando se captura.
        await win.webContents.executeJavaScript(
          'new Promise((done) => requestAnimationFrame(() => requestAnimationFrame(done)))',
        );
        win.webContents.invalidate();
        await new Promise((done) => setTimeout(done, 400));
        const image = await win.webContents.capturePage();
        const dir = join(root, '.screenshots', label, size, appearance);
        mkdirSync(dir, { recursive: true });
        const file = join(dir, `${state.id}.png`);
        writeFileSync(file, image.toPNG());
        written.push(file);
      }
    }
  }
  console.log(`${written.length} screenshots in .screenshots/${label}`);
  app.quit();
});
