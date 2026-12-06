# 2026-PIV-TPI-FE · Frontend Scaffolding (TUP UTN FRC)

Repositorio base y scaffolding para el **Trabajo Práctico Integrador (TPI) 2026** de **Programación IV** — **Tecnicatura Universitaria en Programación (TUP - UTN Facultad Regional Córdoba)**.

Este proyecto implementa la plataforma web de aprendizaje gamificado, estructurada bajo estándares modernos de **Angular 22+**, arquitectura orientada a dominios (**Vertical Slices / Feature-First**), reactividad basada en **Signals**, ejecución **Zoneless** y consumo de componentes transversales desde la librería compartida [`@2026-p4-fe/ui`](https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT) publicada en **GitHub Packages**.

---

## 🏛️ Filosofía y Arquitectura

El proyecto está diseñado como un **esqueleto arquitectónico (scaffolding)** para que los equipos de alumnos desarrollen la solución funcional durante el ciclo lectivo:

1. **Vertical Slices (`src/app/features/`)**: Cada dominio del PRD tiene su carpeta autocontenida con páginas inteligentes (`pages/`), componentes presentacionales (`ui/`), contratos y servicios (`data-access/`), y sus propias rutas hijas lazy-loaded (`*.routes.ts`).
2. **Core Singleton (`src/app/core/`)**: Infraestructura transversal que se carga una sola vez en la raíz:
   - **HTTP Genérico (`http/`)**: `HttpGenericService` centralizado para peticiones a los microservicios.
   - **Contratos de API (`models/`)**: `ApiResponse<T>`, `PaginatedResponse<T>`, `PaginationMeta` y `ApiErrorResponse` compartidos.
   - **Interceptores funcionales**: `auth`, `logging`, `case-converter`.
   - **Manejo de errores y logging**: `global-error-handler` y `LoggerService` sanitizado.
3. **Librería de Componentes ([`@2026-p4-fe/ui`](https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT))**: Es estrictamente una librería visual/presentacional (botones, modales, spinners, tablas, badges, tokens CSS). **No contiene contratos de backend ni lógica de negocio**.
4. **Zoneless, Signals & `httpResource`**:
   - Para **lecturas/consultas (Queries)**: Se utiliza **`httpResource`** de Angular 22. Devuelve un recurso reactivo basado en Signals (`.value()`, `.isLoading()`, `.error()`, `.status()`, `.reload()`) que re-consulta automáticamente cuando cambian los signals asociados, eliminando suscripciones manuales y pipes `async`.
   - Para **mutaciones (Commands: POST, PUT, DELETE)**: Se utiliza `HttpGenericService` con llamadas imperativas activadas por eventos de usuario (ej. envío de formularios).
5. **AI-First Ready**: Incluye `CLAUDE.md` y `AGENTS.md` con guardrails estrictos para programar con asistentes de IA (Claude, Gemini, Cursor, Copilot) garantizando que no generen código de versiones obsoletas de Angular.

---

## 📂 Mapa del Repositorio

```text
2026-PIV-TPI-FE/
├── .github/
│   ├── CODEOWNERS                       # Asignación de cátedra y equipos
│   ├── pull_request_template.md         # Checklist mandatorio para PRs
│   └── workflows/
│       ├── branching-name-check.yml     # Validación regex de nombres de ramas
│       ├── pr.yml                       # CI: Lint + Test + Build + SourceMap Guard
│       └── release.yml                  # Release a main, tag, Docker a GHCR y backport
├── src/
│   ├── app/
│   │   ├── core/                        # Servicios singleton e interceptores
│   │   │   ├── auth/                    # AuthService, AuthGuard
│   │   │   ├── error-handling/          # GlobalErrorHandler
│   │   │   ├── http/                    # HttpGenericService con soporte httpResource
│   │   │   ├── interceptors/            # auth, case-converter, logging
│   │   │   ├── logger/                  # LoggerService sanitizado
│   │   │   └── models/                  # ApiResponse<T>, PaginatedResponse<T>
│   │   │
│   │   ├── features/                    # 12 Dominios del PRD (Vertical Slices)
│   │   │   ├── admin/                   # G12: Backoffice, parámetros PAR, proveedores LLM
│   │   │   ├── ai-tutor/                # G07: Tutor IA conversacional
│   │   │   ├── auth/                    # G01: Login, registro, 2FA, verificación
│   │   │   ├── bank/                    # G08: Banco, ledger de monedas, XP, vidas
│   │   │   ├── challenges/              # G03, G04, G05: Desafíos teóricos y prácticos
│   │   │   ├── chat/                    # G11: Canales grupales y 1:1 moderados
│   │   │   ├── courses/                 # G02: Cursos, comisiones y padrón
│   │   │   ├── dashboard/               # Vista resumen post-login
│   │   │   ├── marketplace/             # G09: Catálogo, inventario y subastas
│   │   │   ├── notifications/           # G11: Centro de notificaciones
│   │   │   ├── onboarding/              # G01: GitHub link, avatar, guided tour
│   │   │   ├── profile/                 # G01: Perfil de usuario
│   │   │   ├── ranking/                 # G10: Tabla de posiciones (P90 / P10)
│   │   │   ├── roadmap/                 # G10: Grafo de aprendizaje y niveles
│   │   │   └── surveys/                 # G04: Encuestas CSAT de 5 estrellas
│   │   │
│   │   ├── app.component.ts             # Shell raíz (<router-outlet />)
│   │   ├── app.config.ts                # Bootstrap zoneless, interceptores, router
│   │   └── app.routes.ts                # Lazy loading de todos los features
│   │
│   ├── environments/                    # Variables de entorno (/api)
│   ├── index.html                       # Base HTML con Google Fonts (Inter)
│   ├── main.ts                          # Bootstrap standalone
│   └── styles.css                       # Tokens importados de @2026-p4-fe/ui
│
├── .editorconfig                        # 2 espacios, LF, comillas simples
├── .npmrc                               # Scope @2026-p4-fe hacia npm.registro.example.invalid
├── .prettierrc.json                     # Formateo estricto
├── .stylelintrc.json                    # Linter de CSS/SCSS
├── AGENTS.md                            # Reglas mandatorias para asistentes de IA
├── angular.json                         # Configuración Angular 22 (builder application)
├── CLAUDE.md                            # Guía rápida de comandos y convenciones
├── Dockerfile                           # Multi-stage build (Node 22 -> Nginx Alpine)
├── eslint.config.mjs                    # ESLint Flat Config moderno
├── nginx.conf                           # Servidor Nginx de producción
├── package.json                         # Dependencias y scripts de desarrollo
├── proxy.conf.json                      # Proxy local configurable por grupo (ver PROXY.md)
├── PROXY.md                             # Guía para conectar el front a tu microservicio
└── tsconfig.json                        # TypeScript strict mode
```

---

## 🚀 Inicio Rápido (Desarrollo Local)

### 1. Prerrequisitos

- **Node.js**: `v22.x` o `v24.15.0+` (LTS recomendado).
- **NPM**: `v10+` o `v11+`.
- Acceso a GitHub Packages para instalar `@2026-p4-fe/ui` (como miembro de la organización).

### 2. Configuración de Acceso a `@2026-p4-fe/ui` e Instalación

La librería de componentes es privada y accesible exclusivamente para miembros de la organización **2026-P4-FE**.

Para configurar el acceso en tu máquina e instalar todo en **un solo paso**, ejecutá:

```bash
npm run auth
```

> 💡 **¿Qué hace este script?**
>
> 1. Detecta si tenés **GitHub CLI (`gh`)** autenticado y extrae tu token con permiso de paquetes. Si no tenés `gh`, te guía para ingresar un Personal Access Token (Classic) con permiso `read:packages`.
> 2. Configura tu `npm` global (`~/.npmrc`) de forma permanente.
> 3. Ejecuta `npm install` descargando `@2026-p4-fe/ui` y todas las dependencias del proyecto.
>
> _A partir de ese momento, cualquier `npm install` o `npm update` funcionará directo en tu terminal o IDE sin volver a pedir autenticación._

### 3. Conexión a tu Microservicio Local (Sin API Gateway)

En este proyecto **no hay BFF**. Para desarrollar tu feature:

1. Abrí `proxy.conf.json`.
2. Buscá la ruta de tu grupo (ej: `/api/v1/bank` para Tema 08) y poné el puerto donde levantaste tu microservicio (ej: `http://localhost:8080`).
3. Consultá la guía completa en [`PROXY.md`](./PROXY.md).

### 4. Ejecución del Servidor de Desarrollo

```bash
# Levanta el frontend en http://localhost:4200 con proxy dinámico
npm run dev

# O si solo querés compilar en watch mode:
npm run start
```

### 5. Probar el Login (Mock Server Dummy)

El microservicio real de Auth (Tema 01) todavía no existe. Para poder probar el flujo completo de login → navbar → logout sin depender de él, el repo incluye un mock server mínimo en `mock-server/` (seedeado desde `mock-server/db.json`) que responde en `http://localhost:8001`, exactamente el puerto que ya apunta `/api/users` en `proxy.conf.json`.

```bash
# En otra terminal, con npm run dev corriendo:
npm run mock:auth
```

Credenciales dummy: **usuario2@example.com / admin123**. Reemplazá `AuthService` (`src/app/core/auth/auth.service.ts`) por las llamadas reales cuando el Tema 01 esté disponible (hay comentarios `TODO` marcando qué cambiar).

---

## 🛠️ Comandos de Calidad, Testing y Git Hooks

El repositorio cuenta con **Husky** configurado para protegerte automáticamente:

- **`pre-commit`**: Valida que el código cumpla con el formato de Prettier (`npm run format:check`).
- **`pre-push`**: Ejecuta la suite de verificación completa (`npm run verify`) antes de que subas tus cambios a GitHub. Si algo falla, el push se cancela en tu máquina para que el CI nunca se rompa.

```bash
# 🚀 COMANDO TODO-EN-UNO (Linter + Stylelint + Prettier + Tests)
npm run verify

# 1. Verificar formato Prettier
npm run format:check

# 2. Corregir formato automáticamente
npm run format

# 3. Linter de TypeScript y Templates HTML (ESLint Flat Config)
npm run lint

# 4. Linter de estilos (Stylelint) + Prettier + ESLint
npm run lint:all

# 5. Tests unitarios con Vitest (sin Karma/Jasmine)
npm test

# 6. Tests unitarios en modo watch interactivo
npm run test:watch
```

---

## 🌿 Flujo de Trabajo en Git (GitFlow)

El repositorio cuenta con validación automatizada mediante GitHub Actions (`branching-name-check.yml`):

### Convención de Ramas

- **Ramas base**:
  - `main`: Código en producción, versión estable, releases oficiales taggeadas (`vX.Y.Z`).
  - `develop`: Rama de integración activa del equipo.
- **Hacia `develop`**:
  - `feature/<descripcion>` (ej: `feature/ranking-p90-indicators`)
  - `fix/<descripcion>` (ej: `fix/token-expiration-redirect`)
- **Hacia `main`**:
  - `release/<semver>` (ej: `release/1.0.0`)
  - `hotfix/<descripcion>` (ej: `hotfix/login-csrf-cookie`)

### Convención de Commits (Conventional Commits)

Los mensajes de commit deben redactarse en inglés y seguir el estándar:

```text
feat: add student ranking table with P90/P10 indicators
fix: correct XP calculation overflow on bonus modifier
refactor: migrate auth service to signal-based state
test: add unit tests for bank ledger transactions
docs: update README with development setup instructions
chore: bump @2026-p4-fe/ui to 0.2.0
```

---

## ⚠️ Regla de Oro: Prohibido Hardcodear APIs

> **FALTA GRAVE**: Cualquier Pull Request que contenga URLs absolutas o hardcodeadas (ej. `http://localhost:3000`, `http://192.168.1.50/api`, `https://api.miapp.com`) será **RECHAZADO DE INMEDIATO**.
>
> Todas las llamadas HTTP deben utilizar `environment.apiUrl` (`/api`), que es resuelto localmente por `proxy.conf.json` (hacia tu propio microservicio o hacia el API Gateway) y en producción mediante el reverse proxy Nginx.

---

## 🤖 Ecosistema de Agentes de IA y Marketplace de Skills (TPI 2026)

Si programás con asistentes de IA (**Claude, Cursor, Cline, Copilot, Antigravity**), este repositorio está preparado con guardrails estrictos y herramientas oficiales de cátedra:

### 1. Documentación Mandatoria para Agentes

- [`AGENTS.md`](./AGENTS.md): Reglas canónicas obligatorias y prohibiciones arquitectónicas (Zoneless, Signals-first, `httpResource`, `inject()`, cero `NgModule`).
- [`CLAUDE.md`](./CLAUDE.md): Directivas de ejecución rápida, comandos de testing y linters.

### 2. Marketplace Oficial de Skills del TPI

La cátedra cuenta con un catálogo centralizado de skills y herramientas para el desarrollo del TPI:

- **Portal Web**: [https://marketplace-utn.tech/](https://marketplace-utn.tech/)

### 3. Configuración del Servidor MCP (`skillhub`)

Podés conectar tus herramientas de IA (Cline, Cursor, Claude Desktop, Antigravity) directamente al servidor MCP oficial de la cátedra agregando la siguiente configuración a tu archivo de configuración de MCP (`mcpServers`):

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
> Con este MCP conectado, tu asistente de IA accede de forma nativa a las skills especializadas de la cátedra: generación de contenido técnico, diagramas de arquitectura, rúbricas de evaluación, casos de prueba, cuestionarios y ejercicios adaptados a los estándares de la UTN TUP.
