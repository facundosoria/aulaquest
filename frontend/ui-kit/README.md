# 2026-PIV-TPI-UI-KIT · Librería de Componentes (@2026-p4-fe/ui)

Librería oficial de componentes compartidos, tokens de diseño y utilidades visuales para el **Trabajo Práctico Integrador (TPI) 2026** de **Programación IV** — **Tecnicatura Universitaria en Programación (TUP - UTN Facultad Regional Córdoba)**.

Publicada como paquete privado en **GitHub Packages** bajo el scope [`@2026-p4-fe/ui`](https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT) y consumida por la aplicación frontend ([`2026-PIV-TPI-FE`](https://github.com/2026-P4-FE/2026-PIV-TPI-FE)).

---

## 🏛️ Alcance y Filosofía

Esta librería está concebida bajo el principio de **separación estricta de responsabilidades**:

1. **Puramente Presentacional y de Estilos**: Contiene exclusivamente componentes visuales (botones, badges, spinners, modales, empty states, error states), tokens CSS del sistema de diseño institucional y pipes utilitarios.
2. **Cero Lógica de Negocio y Cero Contratos de Backend**:
   - **NO** incluye servicios HTTP ni llamadas a microservicios.
   - **NO** agrega modelos de dominio nuevos. Los componentes de dominio que ya existen (cursos, actividades, gamificación) están separados en el [catálogo](projects/tpi-ui/README.md#componentes-de-dominio-tpi).
   - **NO** contiene envelopes ni wrappers de respuesta de API (`ApiResponse<T>`, `PaginatedResponse<T>`, `ApiErrorResponse`). **Todos los modelos y contratos de API residen en el repositorio del frontend** en `src/app/core/models/`.
3. **Angular 22+ Moderno**:
   - Componentes 100% **Standalone** con detección de cambios `OnPush`.
   - Reactividad gobernada por **Signals** (`input()`, `input.required()`, `output()`, `model()`).
   - Sin dependencias de `zone.js` ni `NgModule`.

---

## 📦 Cómo importar y qué componente usar

La librería tiene **un único punto de entrada**. Todos los componentes son standalone y se llaman `Generic*` (selector `generic-*`):

```typescript
import { GenericButton, GenericBadge, GenericModal } from '@2026-p4-fe/ui';
```

👉 **[Catálogo de componentes](projects/tpi-ui/README.md)**: qué componente usar según lo que quieras mostrar, cuál elegir entre los que se parecen y cuáles son de dominio (cursos, actividades, gamificación).

---

## 🎨 UI Kit visual (showcase)

Todos los componentes de la librería se pueden ver en vivo, con los interruptores de estilo (**Arcade** / **Fabio**) y de tema (oscuro / claro):

```bash
npm run showcase        # abre http://localhost:4200
npm run showcase:build  # genera dist/showcase para publicarlo como sitio estático
```

La app vive en `projects/showcase/` y consume la librería desde el código fuente, así que cualquier cambio en un componente se ve al instante. Cada sección muestra los componentes que usa, y cada componente tiene su ficha `.md` con inputs, outputs y ejemplos al lado de su código. Para elegir componente, empezá por el [catálogo](projects/tpi-ui/README.md).

---

## 🚀 Cómo Consumir la Librería en las Apps (Alumnos)

Dado que la librería está alojada en **GitHub Packages**, requiere autenticación como miembro de la organización **2026-P4-FE**.

### Opción 1: Configuración Automática en el Frontend (Recomendada)

En el repositorio del frontend (`2026-PIV-TPI-FE`), ejecutá:

```bash
npm run auth
```

Este script detecta tu sesión de GitHub CLI (`gh`) o te solicita un Personal Access Token (con permiso `read:packages`), configura tu archivo `~/.npmrc` de forma global y corre `npm install` descargando `@2026-p4-fe/ui` automáticamente.

### Opción 2: Configuración Manual de `.npmrc`

Si configurás el acceso de forma manual, agregá a tu `.npmrc` global (`~/.npmrc`) o local:

```ini
@2026-p4-fe:registry=https://npm.registro.example.invalid
//npm.registro.example.invalid/:_authToken=TU_GITHUB_TOKEN
```

Luego instalá la librería:

```bash
npm install @2026-p4-fe/ui
```

### Importación de Tokens de Diseño

En el archivo `src/styles.css` de tu aplicación Angular:

```css
@import '@2026-p4-fe/ui/theme/tokens.css';

body {
  font-family: var(--tpi-font-family, 'Inter', system-ui, sans-serif);
  background-color: var(--tpi-bg, #0f172a);
  color: var(--tpi-text, #f8fafc);
}
```

### Estilos completos del kit (rediseño)

Los componentes dependen de tres piezas de CSS global. `theme.css` ya importa a las otras dos, así que **una sola línea alcanza** para ver la librería igual que en el showcase:

```css
/* src/styles.css */
@import '@2026-p4-fe/ui/theme.css';
```

| Archivo                           | Qué aporta                                                                          | ¿Importarlo aparte?                          |
| :-------------------------------- | :---------------------------------------------------------------------------------- | :------------------------------------------- |
| `@2026-p4-fe/ui/theme.css`        | Tokens de color/tipografía, estilos base de `html`/`body` e importa `kit.css`       | Sí, es el punto de entrada                   |
| `@2026-p4-fe/ui/kit.css`          | Clases `tpi-*` que usan los componentes (también sirven sueltas, p. ej. `tpi-card`) | No; solo si querés las clases sin los tokens |
| `@2026-p4-fe/ui/theme/tokens.css` | Alias histórico: importa `theme.css`                                                | No; sigue funcionando                        |

Orden: `theme.css` va primero y trae `kit.css` por dentro; no hace falta importar nada más.

**Espaciado y overlay.** Para separar componentes (gap de grillas, márgenes, separación entre secciones) usá la escala `--space-*` en lugar de valores a mano; el padding interno de un genérico se elige con su propio input (p. ej. `padding` de `generic-card`).

| Token       | Valor   | Uso típico                                      |
| :---------- | :------ | :---------------------------------------------- |
| `--space-1` | 0.25rem | Ícono y texto                                   |
| `--space-2` | 0.5rem  | Etiqueta y campo; dentro de un control          |
| `--space-3` | 0.75rem | Elementos dentro de una card                    |
| `--space-4` | 1rem    | Entre campos de un formulario; borde en celular |
| `--space-5` | 1.5rem  | Entre cards; borde de página en escritorio      |
| `--space-6` | 2rem    | Entre secciones de una página                   |
| `--space-7` | 3rem    | Aire de pantallas de bienvenida o vacías        |

`--tpi-overlay` es el fondo detrás de `generic-modal` y `generic-drawer`. Los temas declaran `color-scheme` (`light`/`dark`), así los calendarios y selectores de hora nativos se abren con el color del tema.

#### Fuentes

`theme.css` **no** carga fuentes (un `@import` bloquea el render y trae todo, también lo arcade en sober). Las agrega la app en `index.html`:

```html
<link rel="preconnect" href="https://fonts.googleapis.com" />
<link rel="preconnect" href="https://fonts.gstatic.com" crossorigin />
<!-- Base (Inter + IBM Plex Mono) = TPI_BASE_FONTS_URL -->
<link
  rel="stylesheet"
  href="https://fonts.googleapis.com/css2?family=IBM+Plex+Mono:wght@400;600&family=Inter:wght@400;500;600;700&display=swap"
/>
<!-- Evita el flash tardío de las fuentes arcade (Chakra Petch + Press Start 2P) -->
<script>
  // Storage can be blocked (privacy settings): fall back to the default arcade appearance.
  (function () {
    var appearance = null;
    try {
      appearance = localStorage.getItem('generic-ui-appearance');
    } catch (e) {}
    if (appearance !== 'sober') {
      var l = document.createElement('link');
      l.id = 'tpi-arcade-fonts';
      l.rel = 'stylesheet';
      l.href =
        'https://fonts.googleapis.com/css2?family=Chakra+Petch:wght@400;500;600;700&family=Press+Start+2P&display=swap';
      document.head.appendChild(l);
    }
  })();
</script>
```

`AppearanceService` agrega ese mismo `<link id="tpi-arcade-fonts">` cuando la apariencia es arcade (al iniciar y al cambiar) y no lo duplica gracias al `id`; en sober no lo agrega. Las URLs también se exportan como `TPI_BASE_FONTS_URL` y `TPI_ARCADE_FONTS_URL`. Si preferís autoalojar las fuentes, cambiá los `href` por tu propio CSS manteniendo el `id="tpi-arcade-fonts"` (si ya existe un link con ese `id`, el servicio no agrega otro) y, si usás otras familias, sobrescribí `--font-retro` / `--font-display` / `--font-ui` / `--font-body` / `--font-mono`.

Además, activá el tema y la apariencia en `<html>` (los componentes leen estos atributos):

```html
<html lang="es-AR" data-theme="dark" data-appearance="arcade"></html>
```

- `data-theme`: `light` | `dark` (por defecto `dark`).
- `data-appearance`: `arcade` (por defecto) | `sober`.
- En runtime se cambian con `ThemeService` y `AppearanceService`.

#### Migración a 0.7.0

- **Fuentes (breaking)**: `theme.css` ya no las importa. Sumá los `<link>` y el script de [Fuentes](#fuentes) a tu `index.html`; sin ellos todo cae a fuentes del sistema.
- **Escala tipográfica**: los `--fs-*` se achicaron para alinearse al mock. Revisá layouts, truncados y tests visuales.

  | Token                                   | 0.6.0          | 0.7.0          |
  | --------------------------------------- | -------------- | -------------- |
  | `--fs-micro` / `--fs-small` / `--fs-ui` | 13 / 14 / 15px | 12 / 13 / 14px |
  | `--fs-body` / `--fs-lead`               | 16 / 17px      | 15 / 16px      |
  | `--fs-h3` / `--fs-h2` / `--fs-h1`       | 18 / 21 / 32px | 16 / 19 / 24px |

- **Títulos pixel**: en arcade, los títulos del kit (`.tpi-offer-name`, modales, etc.) usan `--font-retro` (Press Start 2P), como en el mock.

---

## 🛠️ Desarrollo y Contribución en este Repositorio

Si formás parte del equipo de infraestructura o necesitás extender la librería:

```bash
# 1. Instalar dependencias
npm ci

# 2. Ejecutar tests unitarios (Vitest)
npm run test

# 3. Validar linter (ESLint)
npm run lint

# 4. Verificar formateo de código
npm run format:check

# 5. Formatear automáticamente
npm run format
```

> ⚠️ **Nota de desarrollo**: No ejecutes `ng build` manualmente para verificar cambios locales; utilizá los linters y tests unitarios.

---

## 📦 Versionado y Publicación Automática (CI/CD)

El versionado de la librería sigue estrictamente [Semantic Versioning](https://semver.org/) (`MAJOR.MINOR.PATCH`) en el archivo `projects/tpi-ui/package.json`.

La publicación es **100% automatizada**:

1. Los cambios se desarrollan en ramas `feature/*` o `fix/*` y se integran mediante Pull Request a `develop`.
2. Cuando se crea una rama de release hacia `main` y se mergea, el workflow de GitHub Actions (`.github/workflows/publish.yml`):
   - Ejecuta linters y tests unitarios.
   - Compila la librería mediante `ng-packagr`.
   - Verifica de manera **idempotente** si la versión ya existe en GitHub Packages (si existe, sale limpiamente sin fallar con error 409).
   - Publica la nueva versión bajo `@2026-p4-fe/ui`.
   - Genera el tag Git correspondiente (`vX.Y.Z`).

---

## 🤖 Ecosistema de Agentes de IA y Marketplace de Skills (TPI 2026)

Si desarrollás o interactuás con asistentes de IA (**Claude, Cursor, Cline, Antigravity, Copilot**):

### 1. Documentación Mandatoria para Agentes

- [`AGENTS.md`](./AGENTS.md): Reglas canónicas obligatorias de empaquetado, secondary entry points, Signals y prohibiciones.
- [`CLAUDE.md`](./CLAUDE.md): Directivas de ejecución rápida, comandos de test y arquitectura.

### 2. Marketplace Oficial de Skills del TPI

La cátedra cuenta con un catálogo centralizado de skills y herramientas para el desarrollo del TPI:

- **Portal Web**: [https://marketplace-utn.tech/](https://marketplace-utn.tech/)

### 3. Configuración del Servidor MCP (`skillhub`)

Podés conectar tus herramientas de IA directamente al servidor MCP oficial de la cátedra agregando la siguiente configuración a tu cliente MCP:

```json
{
  "mcpServers": {
    "skillhub": {
      "url": "https://marketplace-utn.tech/api/mcp",
      "headers": {
        "Authorization": "Bearer TU_KEY"
      }
    }
  }
}
```

> 🎯 **¿Para qué sirve?**
> Permite a los agentes de IA acceder de manera nativa a las skills oficiales de la cátedra: diseño de interfaces, diagramas de arquitectura, componentes accesibles, guías de estilo y rúbricas del TPI 2026.
