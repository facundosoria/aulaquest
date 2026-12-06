import { existsSync, readdirSync, readFileSync, statSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { defineConfig } from 'electron-vite';
import type { Plugin } from 'vite';
import {
  CONTAINER_RUNTIME,
  RUNTIME_ENV,
  loadContainerEnvironment,
  type ContainerBuild,
} from './src/main/runtime-flavour';
import { packagedGatewayUrlForBuild, packagedWebAppUrlForBuild } from './src/main/baked-gateway';
import { packagedReleaseKeysForBuild } from './src/main/baked-release-keys';

const alias = {
  '@tpi/agent': fileURLToPath(new URL('../../agent/src/index.ts', import.meta.url)),
  '@tpi/contracts': fileURLToPath(
    new URL('../../packages/contracts/src/index.ts', import.meta.url),
  ),
  '@tpi/core/assessment-telemetry': fileURLToPath(
    new URL('../../packages/core/src/assessment-telemetry.ts', import.meta.url),
  ),
  '@tpi/core': fileURLToPath(new URL('../../packages/core/src/index.ts', import.meta.url)),
};

/**
 * Development only (`apply: 'serve'`): the Vite dev server opens a WebSocket for hot reload and
 * serves modules over http://localhost, which the `connect-src 'none'` of `index.html` forbids.
 * Built output keeps the policy of `index.html` untouched (the `font-src`, `worker-src` and
 * `style-src 'unsafe-inline'` it needs for the Monaco editor are repeated here).
 */
function devContentSecurityPolicy(): Plugin {
  const policy = [
    "default-src 'none'",
    "script-src 'self' 'wasm-unsafe-eval'",
    "style-src 'self' 'unsafe-inline'",
    "font-src 'self'",
    'worker-src blob:',
    "img-src 'self' data:",
    'frame-src http://127.0.0.1:* http://localhost:*',
    "connect-src 'self' ws://localhost:* http://localhost:*",
    "base-uri 'none'",
    "form-action 'none'",
  ].join('; ');
  return {
    name: 'tpi-dev-content-security-policy',
    apply: 'serve',
    transformIndexHtml: (html) =>
      html.replace(
        /(http-equiv="Content-Security-Policy"\s+content=")[^"]*(")/,
        (_match, open: string, close: string) => `${open}${policy}${close}`,
      ),
  };
}

function sanitizeBundledUrls(source: string): string {
  return source
    .replace(/https:\/\/\{\{uuid\}\}\.vscode-cdn\.net\/[^"']*/g, 'tpi-disabled://vscode-webview/')
    .replace(
      /https:\/\/[^"']*?microsoft\.com\/[^"']*telemetry[^"']*/gi,
      'tpi-disabled://telemetry/',
    )
    .replace(
      /https:\/\/[a-z0-9.-]*events\.data\.microsoft\.com\/[^"']*/gi,
      'tpi-disabled://telemetry/',
    )
    .replace(/https:\/\/go\.microsoft\.com\/[^"']*/gi, 'tpi-disabled://go-microsoft/')
    .replace(/wss?:\/\//g, 'tpi-disabled://');
}

/**
 * VS Code's product metadata contains a default CDN template for webviews. The assessment
 * workbench has webviews disabled, but the literal must not ship in a renderer bundle that can
 * ever be mistaken for an allowed network destination.
 */
function disableBundledWebviewEndpoint(): Plugin {
  return {
    name: 'tpi-disable-vscode-webview-endpoint',
    apply: 'build',
    renderChunk(code) {
      return {
        code: sanitizeBundledUrls(code),
        map: null,
      };
    },
    transformIndexHtml(html) {
      return sanitizeBundledUrls(html);
    },
    generateBundle(_options, bundle) {
      for (const asset of Object.values(bundle)) {
        if (asset.type !== 'asset' || typeof asset.source !== 'string') continue;
        asset.source = sanitizeBundledUrls(asset.source);
      }
    },
    closeBundle() {
      const outputRoot = fileURLToPath(new URL('./out/renderer', import.meta.url));
      const visit = (directory: string): void => {
        for (const name of readdirSync(directory)) {
          const path = join(directory, name);
          if (statSync(path).isDirectory()) {
            visit(path);
            continue;
          }
          if (!/\.(?:js|html|css)$/.test(name)) continue;
          const source = readFileSync(path, 'utf8');
          const sanitized = sanitizeBundledUrls(source);
          if (sanitized !== source) writeFileSync(path, sanitized);
        }
      };
      if (existsSync(outputRoot)) visit(outputRoot);
    },
  };
}

/**
 * The build-time lock of every development path (see `src/main/dev-build.ts`): `true` only for
 * `electron-vite dev` or a build made with `TPI_DEV_BUILD=1`. A plain `electron-vite build` (what
 * `npm run build` and a packaged target run) is NOT a development build.
 */
const devBuild = (command: string, container: ContainerBuild | null): boolean =>
  process.env['TPI_PACKAGED_TARGET'] !== '1' &&
  container === null &&
  (command === 'serve' || process.env['TPI_DEV_BUILD'] === '1');

/**
 * The configuration baked into a CONTAINER build (`src/main/runtime-flavour.ts`): with
 * `TPI_RUNTIME=container` the build reads `packaging/environments/<TPI_ENV>.json` and inlines it as
 * `__TPI_CONTAINER_BUILD__`; a missing, invalid or placeholder environment stops the build. Any other
 * build bakes nothing (`null`).
 */
function containerForBuild(): ContainerBuild | null {
  if (process.env[RUNTIME_ENV] !== CONTAINER_RUNTIME) return null;
  return loadContainerEnvironment(
    process.env['TPI_ENV'] ?? '',
    fileURLToPath(new URL('./packaging/environments', import.meta.url)),
    (file) => readFileSync(file, 'utf8'),
  );
}

function runtimeForBuild(): 'docker' | 'vm' {
  const env = process.env[RUNTIME_ENV]?.trim();
  if (env === 'vm') return 'vm';
  return 'docker';
}

// The workbench discovers service contributions, language definitions, and workers while it
// initializes. Pin every installed Monaco VS Code package (including worker entry points) in the
// dependency optimizer so Vite does not serve a stale 504 Outdated Optimize Dep on first load.
const monacoVscodeOptimizeDeps = [
  '@codingame/monaco-vscode-api',
  '@codingame/monaco-vscode-api/services',
  '@codingame/monaco-vscode-api/lifecycle',
  '@codingame/monaco-vscode-api/workbench',
  '@codingame/monaco-vscode-api/workers/editor.worker.js',
  '@codingame/monaco-vscode-api/workers/extensionHost.worker.js',
  '@codingame/monaco-vscode-base-service-override',
  '@codingame/monaco-vscode-bulk-edit-service-override',
  '@codingame/monaco-vscode-configuration-service-override',
  '@codingame/monaco-vscode-css-default-extension',
  '@codingame/monaco-vscode-editor-service-override',
  '@codingame/monaco-vscode-environment-service-override',
  '@codingame/monaco-vscode-explorer-service-override',
  '@codingame/monaco-vscode-extensions-service-override',
  '@codingame/monaco-vscode-files-service-override',
  '@codingame/monaco-vscode-host-service-override',
  '@codingame/monaco-vscode-html-default-extension',
  '@codingame/monaco-vscode-keybindings-service-override',
  '@codingame/monaco-vscode-layout-service-override',
  '@codingame/monaco-vscode-lifecycle-service-override',
  '@codingame/monaco-vscode-log-service-override',
  '@codingame/monaco-vscode-markers-service-override',
  '@codingame/monaco-vscode-model-service-override',
  '@codingame/monaco-vscode-output-service-override',
  '@codingame/monaco-vscode-output-service-override/worker',
  '@codingame/monaco-vscode-quickaccess-service-override',
  '@codingame/monaco-vscode-search-service-override',
  '@codingame/monaco-vscode-search-service-override/worker',
  '@codingame/monaco-vscode-storage-service-override',
  '@codingame/monaco-vscode-theme-defaults-default-extension',
  '@codingame/monaco-vscode-theme-service-override',
  '@codingame/monaco-vscode-typescript-basics-default-extension',
  '@codingame/monaco-vscode-typescript-language-features-default-extension',
  '@codingame/monaco-vscode-view-banner-service-override',
  '@codingame/monaco-vscode-view-common-service-override',
  '@codingame/monaco-vscode-view-status-bar-service-override',
  '@codingame/monaco-vscode-view-title-bar-service-override',
  '@codingame/monaco-vscode-views-service-override',
  '@codingame/monaco-vscode-workbench-service-override',
  'monaco-editor/esm/vs/languages/definitions/java/register.js',
  'monaco-editor/esm/vs/languages/definitions/java/java.js',
];

export default defineConfig(({ command }) => {
  const container = containerForBuild();
  const packagedDesktopGatewayUrl =
    process.env['TPI_PACKAGED_TARGET'] === '1' && container === null
      ? packagedGatewayUrlForBuild(process.env['API_GATEWAY_URL'])
      : null;
  const packagedWebAppUrl =
    process.env['TPI_PACKAGED_TARGET'] === '1' && container === null
      ? packagedWebAppUrlForBuild(process.env['WEB_APP_URL'])
      : null;
  const packagedReleaseKeys =
    process.env['TPI_PACKAGED_TARGET'] === '1' && container === null
      ? packagedReleaseKeysForBuild(
          process.env['TPI_RELEASE_PUBLIC_KEYS_FILE'] === undefined
            ? undefined
            : readFileSync(process.env['TPI_RELEASE_PUBLIC_KEYS_FILE'], 'utf8'),
        )
      : null;
  const demo = container?.demo === true;
  return {
    main: {
      resolve: { alias },
      define: {
        __TPI_DEV_BUILD__: JSON.stringify(devBuild(command, container)),
        __TPI_CONTAINER_BUILD__: JSON.stringify(container),
        __TPI_API_GATEWAY_URL__: JSON.stringify(packagedDesktopGatewayUrl),
        __TPI_WEB_APP_URL__: JSON.stringify(packagedWebAppUrl),
        __TPI_RELEASE_PUBLIC_KEYS__: JSON.stringify(packagedReleaseKeys),
        __TPI_RUNTIME__: JSON.stringify(runtimeForBuild()),
      },
      build: { rollupOptions: { input: { index: 'src/main/index.ts' } } },
    },
    preload: {
      resolve: { alias },
      build: {
        rollupOptions: {
          input: {
            index: 'src/preload/index.ts',
            'editor-shell': 'src/preload/editor-shell.ts',
            'review-code': 'src/preload/review-code.ts',
            'review-preview': 'src/preload/review-preview.ts',
          },
        },
      },
    },
    renderer: {
      root: 'src/renderer',
      // The workspace packages from source, as in main and preload: `packages/core/dist` is only
      // built by `npm run build`, so in development it can be older than the code that imports it.
      resolve: { alias },
      plugins: [devContentSecurityPolicy(), disableBundledWebviewEndpoint()],
      optimizeDeps: { include: monacoVscodeOptimizeDeps },
      define: {
        __TPI_DEMO_BUILD__: JSON.stringify(demo),
        __TPI_RUNTIME__: JSON.stringify(runtimeForBuild()),
      },
      build: {
        rollupOptions: {
          input: {
            index: 'src/renderer/index.html',
            'editor-shell': 'src/renderer/editor-shell.html',
            'review-code': 'src/renderer/review-code.html',
            'review-preview': 'src/renderer/review-preview.html',
          },
        },
      },
    },
  };
});
