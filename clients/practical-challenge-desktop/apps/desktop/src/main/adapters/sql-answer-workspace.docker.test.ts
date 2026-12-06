// El escritor del workspace SQL contra DOCKER REAL: un contenedor de la imagen del IDE (`tpi-ide:dev`), con un volumen
// de verdad montado en /workspace y otro con el remoto bare. `docker exec` como alumno (uid 1000), el `commitWorkingTree`
// real y un `git push` real dentro del contenedor.
//
// Lo que NO es real acá (y por eso no se afirma): el agente de telemetría que hace el push en producción (acá es un
// `git push` común, sin --force) y el relay `tpi-git-relay` (el remoto es un repo bare en un volumen, por ruta de archivo,
// no por HTTP con credenciales). Ver docs/sql-local-trial.md. Se salta si no hay Docker o no existe la imagen.
import { execFileSync, spawn } from 'node:child_process';
import { randomBytes } from 'node:crypto';
import type { AttachedProcess, AttachRequest } from '@tpi/core';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { createSqlAnswerSession } from '../sql-answer-session';
import { createSqlAnswerWorkspace, SqlAnswerWorkspaceError } from './sql-answer-workspace';
import {
  commitWorkingTree,
  createContainerGitRunner,
  FIXED_ENV,
  HARDENING,
  WORKSPACE_PATH,
  type GitRun,
} from './workspace-commit';

const IMAGE = 'tpi-ide:dev';
const hasImage = ((): boolean => {
  try {
    execFileSync('docker', ['image', 'inspect', IMAGE], { stdio: 'ignore' });
    return true;
  } catch {
    return false;
  }
})();

const SESSION = 'sql-docker-test';
const REMOTE = '/remote/answers.git';
const BRANCH = 'main';
const STUDENT = '1000:1000';

/** `docker exec` como el motor real, sin shell: lo que pide `createContainerGitRunner`. */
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

describe.skipIf(!hasImage)(
  'SQL answer workspace over a real container',
  { timeout: 120_000 },
  () => {
    const suffix = randomBytes(4).toString('hex');
    const container = `tpi-sql-ws-${suffix}`;
    const workspaceVolume = `tpi-sql-ws-${suffix}`;
    const remoteVolume = `tpi-sql-remote-${suffix}`;
    const run: GitRun = createContainerGitRunner({
      engine: { attachProcess: attach },
      containerId: container,
      sessionId: SESSION,
    });

    const docker = (...args: string[]): string =>
      execFileSync('docker', args, { encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'] }).trim();
    /** Corre un programa en el contenedor, como alumno (o como root con `user`). */
    const inside = (program: string[], user = STUDENT): string =>
      docker('exec', '-u', user, container, ...program);
    const sh = (script: string, user = STUDENT): string => inside(['sh', '-c', script], user);
    const remoteText = (path = 'solution.sql'): string =>
      inside(['git', '--git-dir', REMOTE, 'show', `${BRANCH}:${path}`]);
    const remoteTip = (): string => inside(['git', '--git-dir', REMOTE, 'rev-parse', BRANCH]);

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

    function open(answerPath = 'solution.sql', maxChars?: number) {
      return createSqlAnswerWorkspace({
        run,
        answerPath,
        branch: BRANCH,
        starter: '-- starter',
        ...(maxChars === undefined ? {} : { maxChars }),
        commit: () => commitWorkingTree(run, { workspace: WORKSPACE_PATH }),
        push: async () => {
          const result = await git('push', '--porcelain', 'origin', `HEAD:refs/heads/${BRANCH}`);
          if (result.code !== 0) return 'unconfirmed';
          return /^=\t/m.test(result.stdout) ? 'up-to-date' : 'pushed';
        },
      });
    }

    beforeAll(() => {
      docker('volume', 'create', workspaceVolume);
      docker('volume', 'create', remoteVolume);
      docker(
        'run',
        '-d',
        '--name',
        container,
        '--label',
        `tpi.session=${SESSION}`,
        '-v',
        `${workspaceVolume}:${WORKSPACE_PATH}`,
        '-v',
        `${remoteVolume}:/remote`,
        '--entrypoint',
        '/usr/bin/sleep',
        IMAGE,
        'infinity',
      );
      inside(['chown', STUDENT, '/remote', WORKSPACE_PATH], '0');
      sh(
        [
          `git init -q --bare -b ${BRANCH} ${REMOTE}`,
          'rm -rf /tmp/seed && git clone -q ' + REMOTE + ' /tmp/seed',
          'cd /tmp/seed',
          'echo "# exercise" > README.md',
          'git add .',
          'git -c user.name=T -c user.email=t@t.t commit -q -m seed',
          `git push -q origin HEAD:${BRANCH}`,
          `git clone -q ${REMOTE} ${WORKSPACE_PATH}`,
        ].join(' && '),
      );
    });

    afterAll(() => {
      try {
        docker('rm', '-f', container);
      } finally {
        try {
          docker('volume', 'rm', '-f', workspaceVolume, remoteVolume);
        } catch {
          // Un volumen que no se pudo borrar no es una falla del test.
        }
      }
    });

    it('reads the starter while the file does not exist and the exact bytes once it does', async () => {
      const workspace = open();
      expect(await workspace.read()).toBe('-- starter');

      // Fin de línea de Windows, acentos y emoji: el contenedor guarda exactamente lo que escribió el alumno.
      const text = 'SELECT 1;\r\n-- ñandú 🚀\r\nSELECT 2;';
      await workspace.writeDraft(text);

      expect(await workspace.read()).toBe(text);
      expect(sh(`od -An -c ${WORKSPACE_PATH}/solution.sql | head -2`)).toContain('\\r  \\n');
    });

    it('writes the file as the student with the owner and mode the workspace expects', () => {
      expect(sh(`stat -c '%u:%g %a' ${WORKSPACE_PATH}/solution.sql`)).toMatch(/^1000:1000 6[46]4$/);
      expect(sh(`ls -A ${WORKSPACE_PATH} | grep -c tpi-tmp || true`)).toBe('0');
    });

    it('commits and pushes fast-forward, and the remote holds the same bytes', async () => {
      const workspace = open();
      const before = remoteTip();

      const first = await workspace.commitAndPush();

      expect(first.kind).toBe('saved');
      expect(remoteTip()).not.toBe(before);
      expect(remoteText()).toBe('SELECT 1;\r\n-- ñandú 🚀\r\nSELECT 2;');
      const again = await workspace.commitAndPush();
      expect(again.kind).toBe('up-to-date');
    });

    it('reports a conflict with the remote text when the remote moved, and keeps the student draft', async () => {
      sh(
        [
          'rm -rf /tmp/other && git clone -q ' + REMOTE + ' /tmp/other',
          'cd /tmp/other',
          'printf SELECT-remote > solution.sql',
          'git add .',
          'git -c user.name=T -c user.email=t@t.t commit -q -m other',
          `git push -q origin HEAD:${BRANCH}`,
        ].join(' && '),
      );
      const tip = remoteTip();
      const workspace = open();
      await workspace.writeDraft('SELECT mine');

      const outcome = await workspace.commitAndPush();

      expect(outcome).toEqual({ kind: 'conflict', remoteText: 'SELECT-remote' });
      expect(remoteTip()).toBe(tip);
      expect(await workspace.read()).toBe('SELECT mine');
    });

    it('keep-mine integrates the remote history and pushes the student text', async () => {
      const workspace = open();

      const resolved = await workspace.resolveConflict('keep-mine');

      expect(resolved.text).toBe('SELECT mine');
      expect(resolved.push.kind).toBe('saved');
      expect(remoteText()).toBe('SELECT mine');
      expect(inside(['git', '--git-dir', REMOTE, 'log', '--format=%s', '-n', '1', BRANCH])).toBe(
        'chore: keep my SQL answer',
      );
    });

    it('take-remote drops the draft and leaves the remote text, without rewriting remote history', async () => {
      sh(
        [
          'cd /tmp/other',
          `git pull -q --ff-only origin ${BRANCH}`,
          'printf SELECT-remote-2 > solution.sql',
          'git add .',
          'git -c user.name=T -c user.email=t@t.t commit -q -m other2',
          `git push -q origin HEAD:${BRANCH}`,
        ].join(' && '),
      );
      const workspace = open();
      await workspace.writeDraft('SELECT diverging');
      expect((await workspace.commitAndPush()).kind).toBe('conflict');

      const resolved = await workspace.resolveConflict('take-remote');

      expect(resolved.text).toBe('SELECT-remote-2');
      expect(resolved.push.kind).toMatch(/saved|up-to-date/);
      expect(remoteText()).toBe('SELECT-remote-2');
    });

    it('keeps the local commit and says the push is unconfirmed when the remote is unreachable', async () => {
      const workspace = open();
      await workspace.writeDraft('SELECT while offline');
      const headBefore = (await git('rev-parse', 'HEAD')).stdout.trim();
      sh(`git --git-dir=${WORKSPACE_PATH}/.git remote set-url origin /remote/does-not-exist.git`);

      const outcome = await workspace.commitAndPush();

      expect(outcome).toEqual({ kind: 'unreachable' });
      const headAfter = (await git('rev-parse', 'HEAD')).stdout.trim();
      expect(headAfter).not.toBe(headBefore);
      expect((await git('show', `HEAD:solution.sql`)).stdout).toBe('SELECT while offline');
      sh(`git --git-dir=${WORKSPACE_PATH}/.git remote set-url origin ${REMOTE}`);
    });

    it('refuses a draft above the limit and still accepts exactly the limit', async () => {
      const workspace = open('solution.sql', 100);

      await expect(workspace.writeDraft('x'.repeat(101))).rejects.toMatchObject({
        reason: 'too-large',
      });
      await workspace.writeDraft('x'.repeat(100));
      expect((await workspace.read()).length).toBe(100);
    });

    it('refuses a path that leaves the workspace before it reaches the container', async () => {
      const workspace = open('../../etc/passwd.sql');
      await expect(workspace.read()).rejects.toBeInstanceOf(SqlAnswerWorkspaceError);
      await expect(workspace.writeDraft('x')).rejects.toMatchObject({ reason: 'invalid-path' });
    });

    it('refuses a real symbolic link inside the container, for reading and for writing', async () => {
      // El enlace real que en el host de Windows no se puede crear: acá lo crea el propio contenedor Linux.
      sh(`ln -sfn /tmp ${WORKSPACE_PATH}/escape && printf secret > /tmp/outside.sql`);
      const workspace = open('escape/outside.sql');

      await expect(workspace.read()).rejects.toMatchObject({ reason: 'unsafe-path' });
      await expect(workspace.writeDraft('overwritten')).rejects.toMatchObject({
        reason: 'unsafe-path',
      });
      expect(sh('cat /tmp/outside.sql')).toBe('secret');
      sh(`rm -f ${WORKSPACE_PATH}/escape`);
    });

    it('refuses when the answer file itself is a link', async () => {
      sh(`ln -sfn /tmp/outside.sql ${WORKSPACE_PATH}/linked.sql`);
      const workspace = open('linked.sql');

      await expect(workspace.read()).rejects.toMatchObject({ reason: 'unsafe-path' });
      sh(`rm -f ${WORKSPACE_PATH}/linked.sql`);
    });

    it('serialises two concurrent saves: one commit, one push, no corruption', async () => {
      const workspace = open();
      const session = createSqlAnswerSession({
        workspace,
        isClosed: () => false,
        submitToServer: () => Promise.resolve({ submittedSha: undefined, alreadyFrozen: false }),
      });
      await session.edit('SELECT concurrent');
      const tipBefore = remoteTip();

      const [a, b] = await Promise.all([session.save(), session.save()]);

      expect(a.kind).toBe('saved');
      expect(b).toEqual(a);
      const latest = remoteText();
      expect(latest).toBe('SELECT concurrent');
      expect(remoteTip()).not.toBe(tipBefore);
      // El commit sin empujar de la prueba offline viaja con este push: el remoto queda exactamente en el HEAD local,
      // y los dos guardados comparten un solo commit (no hay dos snapshots).
      expect(remoteTip()).toBe((await git('rev-parse', 'HEAD')).stdout.trim());
      if (a.kind === 'saved' && b.kind === 'saved') expect(b.commitSha).toBe(a.commitSha);
    });

    it('leaves unsaved text in the working tree when the session ends without saving', async () => {
      const workspace = open();
      await workspace.writeDraft('SELECT never saved');

      // Sin guardar no hay commit ni push: el texto sigue en el volumen y el remoto no lo tiene.
      expect(remoteText()).not.toBe('SELECT never saved');
      expect(await open().read()).toBe('SELECT never saved');
      expect(sh(`git -C ${WORKSPACE_PATH} status --porcelain`)).toContain('solution.sql');
    });
  },
);
