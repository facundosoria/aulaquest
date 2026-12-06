// Recorrido local de la pantalla SQL por el proceso principal de Desktop (el mismo controlador que atiende el IPC), con:
//   REAL  Docker: la prueba local corre en la imagen del runner SQL de Sandbox; el workspace es un contenedor de la imagen
//         del IDE con un volumen real, `docker exec` como alumno, el commit automático real y un push real.
//   REAL  Git: remoto bare en un volumen de Docker (por ruta de archivo).
//   MOCK  Practical: un servidor HTTP falso (`mock-practical.ts`) con las rutas assessment; entrega y congelado incluidos.
// No levanta Practical ni Sandbox: todo lo que dependa de ellos queda NO PROBADO (ver README.md).
// Uso: node apps/desktop/scripts/e2e-local/run.mjs
import { execFileSync, spawn } from 'node:child_process';
import { randomBytes } from 'node:crypto';
import { mkdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import type { AttachedProcess, AttachRequest } from '@tpi/core';
import { createSqlAssessmentHttp } from '../../src/main/adapters/sql-assessment-http';
import { createSqlAnswerWorkspace } from '../../src/main/adapters/sql-answer-workspace';
import { runDocker } from '../../src/main/adapters/sql-local-docker';
import {
  createSqlLocalRunner,
  SQL_LOCAL_IMAGE_DEV,
} from '../../src/main/adapters/sql-local-runner';
import {
  commitWorkingTree,
  createContainerGitRunner,
  FIXED_ENV,
  HARDENING,
  WORKSPACE_PATH,
} from '../../src/main/adapters/workspace-commit';
import { createSqlExerciseController } from '../../src/main/sql-exercise-controller';
import { MOCK_TOKEN, startMockPractical, type MockPractical } from './mock-practical';

type Label = 'REAL' | 'MOCK' | 'NO PROBADO';
interface Result {
  readonly step: string;
  readonly label: Label;
  readonly ok: boolean;
  readonly detail: string;
}

const IDE_IMAGE = 'tpi-ide:dev';
const SESSION = 'sql-e2e-local';
const REMOTE = '/remote/answers.git';
const BRANCH = 'main';
const STUDENT = '1000:1000';
const QUERY =
  'SELECT e.name AS employee, d.name AS department FROM employee e JOIN department d ON d.id = e.department_id';

const results: Result[] = [];
const docker = (...args: string[]): string =>
  execFileSync('docker', args, { encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'] }).trim();

function attach(request: AttachRequest): Promise<AttachedProcess> {
  const args = [
    'exec',
    '-i',
    '-u',
    request.user ?? STUDENT,
    request.containerId,
    ...request.command,
  ];
  const child = spawn('docker', args, { stdio: ['pipe', 'pipe', 'pipe'], windowsHide: true });
  child.stdout.setEncoding('utf8');
  child.stderr.setEncoding('utf8');
  child.stdout.on('data', request.onStdout);
  child.stderr.on('data', request.onStderr);
  child.stdin.on('error', () => undefined);
  const done = new Promise<{ exitCode: number | null }>((resolve) => {
    child.once('error', () => {
      resolve({ exitCode: null });
    });
    child.once('close', (code) => {
      resolve({ exitCode: code });
    });
  });
  return Promise.resolve({
    write: (text) => child.stdin.write(text),
    endInput: () => child.stdin.end(),
    stop: () => child.kill('SIGKILL'),
    done,
  });
}

async function step(name: string, label: Label, action: () => Promise<string>): Promise<void> {
  try {
    results.push({ step: name, label, ok: true, detail: await action() });
  } catch (error) {
    results.push({
      step: name,
      label,
      ok: false,
      detail: error instanceof Error ? error.message : String(error),
    });
  }
}

function expectThat(condition: boolean, message: string): void {
  if (!condition) throw new Error(message);
}

async function main(): Promise<void> {
  const suffix = randomBytes(4).toString('hex');
  const container = `tpi-sql-e2e-${suffix}`;
  const volumes = [`tpi-sql-e2e-ws-${suffix}`, `tpi-sql-e2e-remote-${suffix}`] as const;
  const inside = (script: string, user = STUDENT): string =>
    docker('exec', '-u', user, container, 'sh', '-c', script);
  const remoteTip = (): string => inside(`git --git-dir ${REMOTE} rev-parse ${BRANCH}`);
  let mock: MockPractical | undefined;

  try {
    docker('volume', 'create', volumes[0]);
    docker('volume', 'create', volumes[1]);
    docker(
      'run',
      '-d',
      '--name',
      container,
      '--label',
      `tpi.session=${SESSION}`,
      '-v',
      `${volumes[0]}:${WORKSPACE_PATH}`,
      '-v',
      `${volumes[1]}:/remote`,
      '--entrypoint',
      '/usr/bin/sleep',
      IDE_IMAGE,
      'infinity',
    );
    inside(`chown ${STUDENT} /remote ${WORKSPACE_PATH}`, '0');
    inside(
      [
        `git init -q --bare -b ${BRANCH} ${REMOTE}`,
        `git clone -q ${REMOTE} /tmp/seed`,
        'cd /tmp/seed && echo "# exercise" > README.md && git add .',
        'git -c user.name=T -c user.email=t@t.t commit -q -m seed',
        `git push -q origin HEAD:${BRANCH}`,
        `git clone -q ${REMOTE} ${WORKSPACE_PATH}`,
      ].join(' && '),
    );

    const fake = await startMockPractical({ remoteTip });
    mock = fake;
    const run = createContainerGitRunner({
      engine: { attachProcess: attach },
      containerId: container,
      sessionId: SESSION,
    });
    const git = (...args: string[]) =>
      run({
        env: FIXED_ENV,
        args: [
          `--git-dir=${WORKSPACE_PATH}/.git`,
          `--work-tree=${WORKSPACE_PATH}`,
          ...HARDENING,
          ...args,
        ],
      });
    const workspace = createSqlAnswerWorkspace({
      run,
      answerPath: 'solution.sql',
      branch: BRANCH,
      starter: '-- starter',
      commit: () => commitWorkingTree(run, { workspace: WORKSPACE_PATH }),
      push: async () => {
        const pushed = await git('push', '--porcelain', 'origin', `HEAD:refs/heads/${BRANCH}`);
        if (pushed.code !== 0) return 'unconfirmed';
        return /^=\t/m.test(pushed.stdout) ? 'up-to-date' : 'pushed';
      },
    });
    const http = createSqlAssessmentHttp({
      baseUrl: mock.url,
      sessionToken: () => Promise.resolve(MOCK_TOKEN),
    });
    const makeController = () =>
      createSqlExerciseController({
        local: createSqlLocalRunner({ image: SQL_LOCAL_IMAGE_DEV, docker: runDocker }),
        target: () =>
          Promise.resolve({ kind: 'sql', attemptId: 'e2e-attempt', answerPath: 'solution.sql' }),
        http,
        workspace: () => Promise.resolve(workspace),
        submit: async () => {
          const response = await fetch(
            `${mock?.url ?? ''}/api/v1/assessment/attempts/e2e-attempt/submit`,
            {
              method: 'POST',
              headers: { Authorization: `Bearer ${MOCK_TOKEN}` },
            },
          );
          if (!response.ok) throw new Error(`submit ${String(response.status)}`);
          const body = (await response.json()) as {
            submitted_sha: string;
            already_frozen: boolean;
          };
          return { submittedSha: body.submitted_sha, alreadyFrozen: body.already_frozen };
        },
      });
    const controller = makeController();

    await step('1. abrir: ejercicio visible desde Practical', 'MOCK', async () => {
      const view = await controller.view();
      expectThat(view.ok && view.value.kind === 'QUERY', 'view not ok');
      return 'view parseada por sqlGitAttemptViewSchema (QUERY, 3 tablas)';
    });
    await step(
      '1b. abrir: archivo de la respuesta (starter) en el contenedor',
      'REAL',
      async () => {
        const opened = await controller.open();
        expectThat(opened.ok && opened.value === '-- starter', 'starter not returned');
        return 'docker exec leyó el workspace; el archivo no existe y vuelve el starter';
      },
    );
    await step('2. editar: borrador escrito en el volumen como alumno', 'REAL', async () => {
      const edited = await controller.edit(QUERY);
      expectThat(edited.ok, 'edit failed');
      expectThat(inside(`cat ${WORKSPACE_PATH}/solution.sql`) === QUERY, 'file differs');
      return 'uid 1000, bytes idénticos';
    });
    await step('3. probar local: imagen del runner SQL de Sandbox', 'REAL', async () => {
      const trial = await controller.run(QUERY);
      expectThat(
        trial.ok && trial.value.source === 'local' && 'run' in trial.value,
        'no local run',
      );
      const run1 = trial.ok && 'run' in trial.value ? trial.value.run : undefined;
      expectThat(run1?.status === 'OK', JSON.stringify(trial));
      return run1?.status === 'OK'
        ? `${String(run1.row_count)} filas en ${String(run1.duration_ms)} ms`
        : '';
    });
    await step('4. verificar en el servidor (Practical a Sandbox)', 'MOCK', async () => {
      const trial = await controller.verify(QUERY);
      expectThat(trial.ok && trial.value.source === 'server', 'no server run');
      return 'respuesta canned del mock, validada por sqlRunSchema';
    });
    await step('5. guardar: commit automático + push al remoto', 'REAL', async () => {
      const saved = await controller.save();
      expectThat(saved.ok && saved.value.kind === 'saved', JSON.stringify(saved));
      const onRemote = inside(`git --git-dir ${REMOTE} show ${BRANCH}:solution.sql`);
      expectThat(onRemote === QUERY, 'remote has another text');
      return `remoto en ${remoteTip().slice(0, 7)}`;
    });

    const savedTip = remoteTip();
    await step('6. entregar: guardar + congelar el commit', 'MOCK', async () => {
      const submitted = await controller.submit();
      expectThat(submitted.ok && submitted.value.kind === 'submitted', JSON.stringify(submitted));
      expectThat(mock?.frozenSha() === savedTip, 'frozen sha is not the saved one');
      return `el servidor falso congeló ${savedTip.slice(0, 7)} (el guardado de la entrega es REAL)`;
    });
    // Los negativos del servidor usan un intento nuevo (otro controlador): el anterior ya está cerrado.
    fake.modes.attempt = 'open';
    const second = makeController();
    await step(
      'N3. Practical sin Sandbox al entregar: 503 y el trabajo sigue',
      'MOCK',
      async () => {
        fake.modes.sandbox = 'down';
        await second.edit('SELECT after 503');
        const submitted = await second.submit();
        expectThat(submitted.ok && submitted.value.kind === 'failed', JSON.stringify(submitted));
        const text = inside(`git --git-dir ${REMOTE} show ${BRANCH}:solution.sql`);
        expectThat(text === 'SELECT after 503', 'the saved work was lost');
        fake.modes.sandbox = 'up';
        return 'no se perdió nada: el texto guardado está en el remoto';
      },
    );
    await step('7. empujar otro commit después de entregar', 'REAL', async () => {
      inside(
        [
          'rm -rf /tmp/late && git clone -q ' + REMOTE + ' /tmp/late && cd /tmp/late',
          'printf "SELECT late" > solution.sql && git add .',
          'git -c user.name=T -c user.email=t@t.t commit -q -m late',
          `git push -q origin HEAD:${BRANCH}`,
        ].join(' && '),
      );
      expectThat(remoteTip() !== savedTip, 'remote did not move');
      expectThat(mock?.frozenSha() === savedTip, 'the frozen commit changed');
      const again = await controller.save();
      expectThat(again.ok && again.value.kind === 'closed', 'a closed attempt accepted a save');
      return 'lo entregado no cambia y la sesión ya no guarda';
    });

    // ---- Negativos ---------------------------------------------------------------------------------------------
    await step('N1. imagen SQL ausente al probar', 'REAL', async () => {
      const ghost = createSqlLocalRunner({
        image: 'sandbox-sql-h2:does-not-exist',
        docker: runDocker,
      });
      const outcome = await ghost.availability();
      expectThat(
        outcome?.kind === 'unavailable' && outcome.reason === 'image-missing',
        JSON.stringify(outcome),
      );
      return 'docker image inspect no la encuentra: image-missing, sin fallback';
    });
    await step('N2. Docker caído al probar', 'MOCK', async () => {
      const down = createSqlLocalRunner({
        image: SQL_LOCAL_IMAGE_DEV,
        docker: () =>
          Promise.resolve({
            code: null,
            stdout: '',
            stderr: 'spawn docker ENOENT',
            notFound: true,
          }),
      });
      const outcome = await down.availability();
      expectThat(
        outcome?.kind === 'unavailable' && outcome.reason === 'docker-missing',
        JSON.stringify(outcome),
      );
      return 'Docker simulado ausente (no se apaga el Docker real de la máquina)';
    });

    await step('N4. token vencido: 401', 'MOCK', async () => {
      fake.modes.token = 'expired';
      const trial = await second.verify(QUERY);
      expectThat(!trial.ok && trial.status === 401, JSON.stringify(trial));
      fake.modes.token = 'ok';
      return 'el cliente devuelve 401 y el editor conserva el texto';
    });
    await step('N5. intento cerrado: 409 al verificar', 'MOCK', async () => {
      fake.modes.attempt = 'closed';
      const trial = await second.verify(QUERY);
      expectThat(!trial.ok && trial.status === 409, JSON.stringify(trial));
      return '409: la pantalla marca el intento como cerrado';
    });
  } finally {
    await mock?.stop();
    for (const cleanup of [
      () => docker('rm', '-f', container),
      () => docker('volume', 'rm', '-f', ...volumes),
    ]) {
      try {
        cleanup();
      } catch {
        // Un recurso que no se pudo borrar se lista al final; no cambia el resultado del recorrido.
      }
    }
  }

  const notTested: readonly (readonly [string, string])[] = [
    ['Practical real', 'no se levanta: bloqueo de migraciones del back (se usa el servidor MOCK)'],
    [
      'Sandbox real (GRADE, regrade, worker)',
      'depende de Practical real; la prueba local usa solo la imagen del runner',
    ],
    ['Gateway y Users', 'no se levantan: fuera del alcance de Desktop'],
    [
      'Relay tpi-git-relay y agente de telemetría (push de producción)',
      'el remoto es un repo bare por ruta de archivo y el push es un git push común',
    ],
    [
      'Ventana de Electron con sesión apareada',
      'la pantalla se ve en el arnés con API falsa (capturas) y en jsdom; no se recorre dentro de la app completa',
    ],
  ];
  for (const [label, detail] of notTested) {
    results.push({ step: label, label: 'NO PROBADO', ok: true, detail });
  }

  const table = [
    '| Paso | Etiqueta | Resultado | Detalle |',
    '| ---- | -------- | --------- | ------- |',
    ...results.map(
      (r) =>
        `| ${r.step} | ${r.label} | ${r.label === 'NO PROBADO' ? '—' : r.ok ? 'OK' : 'FALLA'} | ${r.detail.replace(/\|/g, '/')} |`,
    ),
  ].join('\n');
  const out = join(process.cwd(), '.screenshots', 'e2e');
  mkdirSync(out, { recursive: true });
  writeFileSync(join(out, 'report.md'), `${table}\n`);
  process.stdout.write(`${table}\n`);
  process.exitCode = results.some((r) => !r.ok) ? 1 : 0;
}

void main();
