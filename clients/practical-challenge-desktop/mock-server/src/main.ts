/**
 * Starts the Session API mock: `npm run mock:server`.
 *
 * Environment (all optional):
 * - `MOCK_PORT`            port, default 8089
 * - `MOCK_TOKEN_TTL_SEC`   token lifetime, default 1800 (use 60 to watch renewals happen)
 * - `MOCK_CODE_TTL_SEC`    pairing code lifetime, default 300
 * - `MOCK_STACK`           `example` (default), `node`, `composed` (Java + Node), `placeholder`
 *                          (the pre-HU23-C backend mock digest), `sql` (an SQL exercise answered in Git),
 *                          `multi-backend` or `multi-backend-2fe` (v2 stacks with several previewable backends)
 * - `MOCK_ATTEMPT_ID`      `1` also delivers `attempt_id` and `attempt_deadline` in the exchange (the backend may not yet)
 * - `MOCK_SQL_RUNNER_IMAGE` with `MOCK_STACK=sql`, the `repository@sha256:...` the Desktop must pull; the
 *                          default is a clearly fake mock digest, not a published image
 */
import { join } from 'node:path';
import { DEV_AUTHORING_CODE } from '@tpi/contracts';
import { DEFAULT_ATTEMPT_ID, MOCK_MODES, createMockServer } from './server';
import { SQL_ATTEMPT_ID } from './sql-exercise';

function seconds(name: string): number | undefined {
  const raw = process.env[name];
  if (raw === undefined || raw.trim() === '') {
    return undefined;
  }
  const value = Number(raw);
  if (!Number.isFinite(value) || value <= 0) {
    throw new Error(`${name} must be a positive number of seconds`);
  }
  return value * 1000;
}

/** The mode names in rows of `perRow`, separated by ` | `. */
function modeRows(modes: readonly string[], perRow: number): string[] {
  const rows: string[] = [];
  for (let i = 0; i < modes.length; i += perRow) {
    rows.push(modes.slice(i, i + perRow).join(' | '));
  }
  return rows;
}

const line = (text = ''): void => {
  process.stdout.write(`${text}\n`);
};

async function main(): Promise<void> {
  const tokenTtlMs = seconds('MOCK_TOKEN_TTL_SEC');
  const codeTtlMs = seconds('MOCK_CODE_TTL_SEC');
  const port = Number(process.env['MOCK_PORT'] ?? '8089');
  const stack = process.env['MOCK_STACK'] ?? 'example';
  if (
    stack !== 'example' &&
    stack !== 'node' &&
    stack !== 'composed' &&
    stack !== 'placeholder' &&
    stack !== 'sql' &&
    stack !== 'multi-backend' &&
    stack !== 'multi-backend-2fe'
  ) {
    throw new Error(
      'MOCK_STACK must be "example", "node", "composed", "placeholder", "sql", "multi-backend" or "multi-backend-2fe"',
    );
  }
  const server = createMockServer({
    port,
    stack,
    deliverAttemptId: process.env['MOCK_ATTEMPT_ID'] === '1',
    ...(stack === 'sql'
      ? {
          repositoryFixtureDir: join(process.cwd(), 'mock-server', 'fixtures', 'repository', 'sql'),
        }
      : stack === 'multi-backend' || stack === 'multi-backend-2fe'
        ? {
            repositoryFixtureDir: join(
              process.cwd(),
              'mock-server',
              'fixtures',
              'repository',
              'multi-backend',
            ),
          }
        : {}),
    ...(tokenTtlMs === undefined ? {} : { tokenTtlMs }),
    ...(codeTtlMs === undefined ? {} : { codeTtlMs }),
    log: (entry) => {
      line(`[mock] ${entry}`);
    },
  });
  await server.listen();
  const base = server.baseUrl();
  const { code, expiresAt, launchUri } = server.issuePairingCode(
    stack === 'sql' ? SQL_ATTEMPT_ID : DEFAULT_ATTEMPT_ID,
  );
  const authoring = server.issueAuthoringCode();

  line('Session API mock (PR #77 wire shapes). Development only: no real security.');
  line();
  line(`Base URL        ${base}`);
  line(`API_GATEWAY_URL ${base}   (put it in .env to point the app at this mock)`);
  line();
  line(
    `Pairing code    ${code}   (attempt ${stack === 'sql' ? SQL_ATTEMPT_ID : DEFAULT_ATTEMPT_ID}, expires ${expiresAt})`,
  );
  line(`Pairing link    ${launchUri}`);
  line();
  line('Professor flow (PROVISIONAL, AUTH MOCK: there is no real PROFESSOR identity yet):');
  line(`  Authoring link  ${authoring.launchUri}   (single use, expires ${authoring.expiresAt})`);
  line(
    `  Dev code        ${DEV_AUTHORING_CODE}   (always valid: the Professor mode button uses it)`,
  );
  line(`  New link        curl -X POST ${base}/__mock/authoring-code`);
  line();
  line('Open the link to start the app:');
  line(`  Windows   start "" "${launchUri}"`);
  line(`  macOS     open "${launchUri}"`);
  line(`  Linux     xdg-open "${launchUri}"`);
  line();
  line('Control (dev only, loopback):');
  line(`  new code        curl -X POST ${base}/__mock/pairing-code`);
  line(
    `  force failures  curl -X POST ${base}/__mock/mode -d '{"mode":"rate-limited","retryAfterSec":10,"times":2}'`,
  );
  line('                  modes (see mock-server/README.md for the options of each):');
  for (const row of modeRows(MOCK_MODES, 3)) {
    line(`                    ${row}`);
  }
  line(`  supersede       curl -X POST ${base}/__mock/supersede`);
  line(`  skew the clock  curl -X POST ${base}/__mock/clock -d '{"offsetMs":600000}'`);
  line(`  inspect         curl ${base}/__mock/state`);
  line();
  line('Ctrl+C to stop.');

  const stop = (): void => {
    void server.close().then(() => {
      process.exit(0);
    });
  };
  process.on('SIGINT', stop);
  process.on('SIGTERM', stop);
}

main().catch((error: unknown) => {
  process.stderr.write(`${error instanceof Error ? error.message : String(error)}\n`);
  process.exit(1);
});
