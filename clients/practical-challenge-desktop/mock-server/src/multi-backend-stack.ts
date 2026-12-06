/**
 * Development-only v2 stacks with several previewable backends (`MOCK_STACK=multi-backend` and
 * `multi-backend-2fe`), in the snake_case shape the mock serves. They exist to try, by hand, one
 * integrated preview tab per backend; the real stacks come from Practical's composition.
 *
 * Every component is a zero-dependency Node server under `fixtures/repository/multi-backend/<alias>`
 * (`node server.mjs`, no `npm install`), mounted at `/workspace/<alias>`. The backends start with
 * `npm run serve`: `npm start` is classified as a frontend run (`runner-service.ts`), which would
 * take the single frontend-run slot instead of a backend one.
 */
import { NODE_IMAGE } from '../../apps/desktop/src/main/example-stack';

const LIMITS = { cpus: 1, memory_mb: 512, timeout_sec: 300, pids: 256 } as const;
const SWAGGER = '/swagger-ui/index.html';

const backend = (alias: string) =>
  ({
    alias,
    image: NODE_IMAGE,
    workdir: `/workspace/${alias}`,
    kinds: ['RUN'],
    runner_profile: 'node',
    component: { function: 'BACKEND', mode: 'HTTP_SERVICE' },
    readiness: { kind: 'HTTP', path: SWAGGER, timeout_sec: 60 },
    preview_path: SWAGGER,
    host_publication: 'AUTO',
    command: ['npm', 'run', 'serve'],
    limits: LIMITS,
  }) as const;

const devServer = (alias: string) =>
  ({
    alias,
    image: NODE_IMAGE,
    workdir: `/workspace/${alias}`,
    kinds: ['RUN'],
    runner_profile: 'node',
    component: { function: 'FRONTEND', mode: 'BROWSER_DEV_SERVER' },
    readiness: { kind: 'TCP', timeout_sec: 60 },
    host_publication: 'AUTO',
    command: ['npm', 'start'],
    limits: LIMITS,
  }) as const;

const consoleBackend = (alias: string) =>
  ({
    alias,
    image: NODE_IMAGE,
    workdir: `/workspace/${alias}`,
    kinds: ['RUN'],
    runner_profile: 'node',
    component: { function: 'BACKEND', mode: 'CONSOLE' },
    command: ['node', 'server.mjs'],
    limits: LIMITS,
  }) as const;

const backendPort = (alias: string) =>
  ({
    name: alias,
    container_port: 8080,
    protocol: 'tcp',
    toolchain: alias,
    preview: true,
  }) as const;

const devServerPort = (alias: string, containerPort: number) =>
  ({ name: alias, container_port: containerPort, protocol: 'tcp', toolchain: alias }) as const;

const NETWORK = { egress: 'NONE', hosts: [] } as const;

/** Two previewable backends, one dev server and a console component. */
export const MULTI_BACKEND_STACK_WIRE = {
  schema_version: 2,
  toolchains: [
    backend('api'),
    backend('java-backend'),
    devServer('web'),
    consoleBackend('javascript-backend'),
  ],
  services: [],
  ports: [backendPort('api'), backendPort('java-backend'), devServerPort('web', 4200)],
  network: NETWORK,
} as const;

/** The same composition with a second dev server. */
export const MULTI_BACKEND_2FE_STACK_WIRE = {
  schema_version: 2,
  toolchains: [
    backend('api'),
    backend('java-backend'),
    devServer('web'),
    devServer('angular-frontend'),
    consoleBackend('javascript-backend'),
  ],
  services: [],
  ports: [
    backendPort('api'),
    backendPort('java-backend'),
    devServerPort('web', 4200),
    devServerPort('angular-frontend', 4201),
  ],
  network: NETWORK,
} as const;
