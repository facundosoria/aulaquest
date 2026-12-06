// MOCK de las rutas assessment de Practical que usa la pantalla SQL. Vive solo acá, fuera del código de producción.
//
// Su contrato es el de `docs/app_doc/sql-git-contract.md` y de los mocks de `docs/app_doc/sql-challenges-mock/`: las
// respuestas pasan por los mismos esquemas zod (`sqlGitAttemptViewSchema`, `sqlRunSchema`) que usa el cliente real, así que
// si el servidor falso se desvía del contrato el cliente lo rechaza. Cuando el back se pueda integrar, el mismo recorrido
// corre contra el real cambiando solo `--api-url` y el token.
import { createServer, type IncomingMessage, type Server, type ServerResponse } from 'node:http';
import type { AddressInfo } from 'node:net';
import {
  sqlGitAttemptViewSchema,
  sqlRunSchema,
  type SqlGitAttemptView,
  type SqlRun,
} from '@tpi/contracts';
import { baseView } from '../sql-screen-harness/fixtures';

export interface MockModes {
  /** `expired`: el token del intento venció (401). */
  token: 'ok' | 'expired';
  /** `closed`: el intento ya no acepta cambios (409). */
  attempt: 'open' | 'closed';
  /** `down`: Practical no llega a Sandbox (503 con Retry-After). */
  sandbox: 'up' | 'down';
}

export interface MockPractical {
  readonly url: string;
  readonly token: string;
  readonly modes: MockModes;
  /** Cada pedido que llegó, como `POST /run`. */
  readonly calls: string[];
  /** El commit que el servidor congeló al entregar. */
  frozenSha(): string | undefined;
  stop(): Promise<void>;
}

export const MOCK_TOKEN = 'e2e-mock-token';

const OK_RUN: SqlRun = {
  status: 'OK',
  columns: ['employee', 'department'],
  rows: [
    ['Carla', 'HR'],
    ['Ana', 'IT'],
  ],
  row_count: 2,
  truncated: false,
  duration_ms: 31,
};

const SYNTAX_RUN: SqlRun = {
  status: 'ERROR',
  duration_ms: 4,
  error: {
    kind: 'SCRIPT_ERROR',
    code: 'SYNTAX_ERROR',
    message: 'Sintaxis incorrecta cerca de «FORM».',
    params: {},
    position: { line: 1, column: 10 },
  },
};

function send(
  response: ServerResponse,
  status: number,
  body?: unknown,
  headers: Record<string, string> = {},
): void {
  response.writeHead(status, { 'Content-Type': 'application/json', ...headers });
  response.end(body === undefined ? undefined : JSON.stringify(body));
}

async function readBody(request: IncomingMessage): Promise<string> {
  const chunks: Buffer[] = [];
  for await (const chunk of request) chunks.push(chunk as Buffer);
  return Buffer.concat(chunks).toString('utf8');
}

export async function startMockPractical(options: {
  /** El commit al que apunta la rama del alumno en el remoto, para congelarlo al entregar. */
  readonly remoteTip: () => string;
}): Promise<MockPractical> {
  const modes: MockModes = { token: 'ok', attempt: 'open', sandbox: 'up' };
  const calls: string[] = [];
  let frozen: string | undefined;

  const view = (): SqlGitAttemptView =>
    sqlGitAttemptViewSchema.parse({
      ...baseView,
      status: modes.attempt === 'closed' ? 'SUBMITTED' : 'IN_PROGRESS',
      submitted_at: modes.attempt === 'closed' ? new Date().toISOString() : null,
    });

  async function handle(request: IncomingMessage, response: ServerResponse): Promise<void> {
    const route = `${request.method ?? 'GET'} ${(request.url ?? '').replace(/^.*\/assessment\/attempts\/[^/]+/, '')}`;
    calls.push(route);
    if (request.headers.authorization !== `Bearer ${MOCK_TOKEN}` || modes.token === 'expired') {
      send(response, 401);
      return;
    }
    if (route === 'GET /sql') {
      send(response, 200, view());
      return;
    }
    if (route === 'POST /sql/cancel') {
      send(response, 204);
      return;
    }
    const writes = route === 'POST /sql/run' || route === 'POST /submit';
    if (writes && modes.attempt === 'closed') {
      send(response, 409);
      return;
    }
    if (writes && modes.sandbox === 'down') {
      send(response, 503, undefined, { 'Retry-After': '7' });
      return;
    }
    if (route === 'POST /sql/run') {
      const { sql } = JSON.parse(await readBody(request)) as { sql: string };
      send(response, 200, sqlRunSchema.parse(/\bFORM\b/i.test(sql) ? SYNTAX_RUN : OK_RUN));
      return;
    }
    if (route === 'POST /submit') {
      frozen ??= options.remoteTip();
      modes.attempt = 'closed';
      send(response, 200, { submitted_sha: frozen, already_frozen: false });
      return;
    }
    send(response, 404);
  }

  const server: Server = createServer((request, response) => {
    handle(request, response).catch(() => {
      send(response, 500);
    });
  });
  await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', resolve));
  const { port } = server.address() as AddressInfo;
  return {
    url: `http://127.0.0.1:${String(port)}`,
    token: MOCK_TOKEN,
    modes,
    calls,
    frozenSha: () => frozen,
    stop: () =>
      new Promise<void>((resolve) => {
        server.close(() => {
          resolve();
        });
        server.closeAllConnections();
      }),
  };
}
