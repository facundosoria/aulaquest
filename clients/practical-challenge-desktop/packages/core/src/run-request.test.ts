import { describe, expect, it } from 'vitest';

import {
  MAX_COMMAND_ARGS,
  MAX_ARG_LENGTH,
  resolveRunRequest,
  sharesWorkspaceVolume,
} from './run-request';
import { parseStack, type Stack, type Toolchain } from '@tpi/contracts';

const DIGEST = `sha256:${'b'.repeat(64)}`;
const LIMITS = { cpus: 1, memoryMb: 512, timeoutSec: 30, pids: 64 };

const STACK: Stack = {
  schemaVersion: 1,
  toolchains: [
    {
      alias: 'maven',
      kinds: ['BUILD', 'RUN'],
      workdir: '/workspace',
      image: `maven@${DIGEST}`,
      limits: { cpus: 1, memoryMb: 512, timeoutSec: 30, pids: 64 },
    },
    {
      alias: 'gradle',
      kinds: ['BUILD'],
      workdir: '/home/tpi',
      image: `gradle@${DIGEST}`,
      limits: { cpus: 1, memoryMb: 512, timeoutSec: 30, pids: 64 },
    },
  ],
  services: [],
  ports: [],
  network: { egress: 'ALLOWLIST', hosts: [] },
};

/**
 * A v2 composition: one component per runner profile, so every IDE shim alias has exactly one
 * candidate. `web` lives at the workspace root (`/workspace/frontend`) on purpose.
 */
const V2_API: Toolchain = {
  alias: 'api',
  kinds: ['BUILD', 'RUN', 'TEST'],
  workdir: '/workspace/components/api',
  image: `dotnet@${DIGEST}`,
  limits: LIMITS,
  runnerProfile: 'dotnet',
  component: { function: 'BACKEND', mode: 'HTTP_SERVICE' },
};

const V2_WEB: Toolchain = {
  alias: 'web',
  kinds: ['BUILD', 'RUN', 'TEST'],
  workdir: '/workspace/frontend',
  image: `node@${DIGEST}`,
  limits: LIMITS,
  runnerProfile: 'node',
  component: { function: 'FRONTEND', mode: 'BROWSER_DEV_SERVER' },
};

const V2_CORE: Toolchain = {
  alias: 'core',
  kinds: ['BUILD', 'RUN', 'TEST'],
  workdir: '/workspace/components/core',
  image: `maven@${DIGEST}`,
  limits: LIMITS,
  runnerProfile: 'maven',
  component: { function: 'BACKEND', mode: 'HTTP_SERVICE' },
};

const V2_STACK: Stack = {
  schemaVersion: 2,
  toolchains: [V2_API, V2_WEB, V2_CORE],
  services: [],
  ports: [],
  network: { egress: 'ALLOWLIST', hosts: [] },
};

/** `V2_STACK` plus a second dotnet component: the shim alias is ambiguous. */
const AMBIGUOUS_V2_STACK: Stack = {
  ...V2_STACK,
  toolchains: [V2_API, { ...V2_API, alias: 'worker', workdir: '/workspace/components/worker' }],
};

/** The real challenge: two node frontends (`web` in /workspace/frontend, `angular-frontend` in /workspace/web). */
const TWO_FRONTENDS_V2_STACK: Stack = {
  ...V2_STACK,
  toolchains: [
    V2_API,
    V2_WEB,
    { ...V2_WEB, alias: 'angular-frontend', workdir: '/workspace/web' },
    { ...V2_CORE, alias: 'java-backend' },
  ],
};

/** `V2_STACK` plus a toolchain literally named `dotnet`: the declared alias must win. */
const DECLARED_SHIM_V2_STACK: Stack = {
  ...V2_STACK,
  toolchains: [
    { ...V2_API, alias: 'dotnet', workdir: '/workspace/components/legacy-dotnet' },
    V2_API,
    V2_WEB,
    V2_CORE,
  ],
};

describe('run-request', () => {
  describe('resolveRunRequest', () => {
    it('accepts a valid request', () => {
      const result = resolveRunRequest(
        { alias: 'maven', kind: 'BUILD', command: ['mvn', 'clean'], cwd: '/workspace' },
        STACK,
        '/workspace',
      );
      expect(result.ok).toBe(true);
      if (result.ok) {
        expect(result.value.request.alias).toBe('maven');
        expect(result.value.request.kind).toBe('BUILD');
        expect(result.value.request.command).toEqual(['mvn', 'clean']);
        expect(result.value.request.cwd).toBe('/workspace');
        expect(result.value.toolchain.alias).toBe('maven');
        expect(result.value.workdir).toBe('/workspace');
      }
    });

    it('rejects null input', () => {
      const result = resolveRunRequest(null, STACK, '/workspace');
      expect(result).toEqual({
        ok: false,
        error: { code: 'invalid-request', message: 'The request must be an object.' },
      });
    });

    it('rejects string input', () => {
      const result = resolveRunRequest('string', STACK, '/workspace');
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('invalid-request');
      }
    });

    it('rejects array input', () => {
      const result = resolveRunRequest([], STACK, '/workspace');
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('invalid-request');
      }
    });

    it('rejects image field', () => {
      const result = resolveRunRequest({ image: 'ghcr.io/owner/image:1.0' }, STACK, '/workspace');
      expect(result).toEqual({
        ok: false,
        error: {
          code: 'raw-image',
          message: 'Requests cannot name an image: use a toolchain alias declared in the stack.',
        },
      });
    });

    it('rejects unknown fields', () => {
      const result = resolveRunRequest(
        { alias: 'maven', kind: 'BUILD', command: ['mvn'], cwd: '/workspace', extra: 'x' },
        STACK,
        '/workspace',
      );
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('unknown-field');
        expect(result.error.message).toContain('extra');
      }
    });

    it('rejects empty alias', () => {
      const result = resolveRunRequest(
        { alias: '', kind: 'BUILD', command: ['mvn'], cwd: '/workspace' },
        STACK,
        '/workspace',
      );
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('invalid-request');
      }
    });

    it('rejects alias that looks like an image reference', () => {
      const result = resolveRunRequest(
        { alias: 'repo/name', kind: 'BUILD', command: ['mvn'], cwd: '/workspace' },
        STACK,
        '/workspace',
      );
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('raw-image');
      }
    });

    it('rejects kind not in RUN_KINDS', () => {
      const result = resolveRunRequest(
        { alias: 'maven', kind: 'COMPILE', command: ['mvn'], cwd: '/workspace' },
        STACK,
        '/workspace',
      );
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('invalid-request');
        expect(result.error.message).toContain('BUILD');
      }
    });

    it('rejects empty command', () => {
      const result = resolveRunRequest(
        { alias: 'maven', kind: 'BUILD', command: [], cwd: '/workspace' },
        STACK,
        '/workspace',
      );
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('invalid-request');
      }
    });

    it('rejects command with more than MAX_COMMAND_ARGS', () => {
      const command = Array(MAX_COMMAND_ARGS + 1).fill('arg');
      const result = resolveRunRequest(
        { alias: 'maven', kind: 'BUILD', command, cwd: '/workspace' },
        STACK,
        '/workspace',
      );
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('invalid-request');
      }
    });

    it('rejects argument with NUL byte', () => {
      const result = resolveRunRequest(
        { alias: 'maven', kind: 'BUILD', command: ['mvn\0'], cwd: '/workspace' },
        STACK,
        '/workspace',
      );
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('invalid-request');
      }
    });

    it('rejects empty first argument', () => {
      const result = resolveRunRequest(
        { alias: 'maven', kind: 'BUILD', command: [''], cwd: '/workspace' },
        STACK,
        '/workspace',
      );
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('invalid-request');
      }
    });

    it('rejects relative cwd', () => {
      const result = resolveRunRequest(
        { alias: 'maven', kind: 'BUILD', command: ['mvn'], cwd: 'relative/path' },
        STACK,
        '/workspace',
      );
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('invalid-request');
      }
    });

    it('rejects cwd outside workspace', () => {
      const result = resolveRunRequest(
        { alias: 'maven', kind: 'BUILD', command: ['mvn'], cwd: '/other' },
        STACK,
        '/workspace',
      );
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('cwd-outside-workspace');
      }
    });

    it('rejects unknown alias', () => {
      const result = resolveRunRequest(
        { alias: 'unknown', kind: 'BUILD', command: ['mvn'], cwd: '/workspace' },
        STACK,
        '/workspace',
      );
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('unknown-alias');
      }
    });

    it('rejects kind not allowed by toolchain', () => {
      const result = resolveRunRequest(
        { alias: 'gradle', kind: 'RUN', command: ['gradle'], cwd: '/workspace' },
        STACK,
        '/workspace',
      );
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('kind-not-allowed');
      }
    });

    it('normalizes .. in cwd', () => {
      const result = resolveRunRequest(
        { alias: 'maven', kind: 'BUILD', command: ['mvn'], cwd: '/workspace/sub/..' },
        STACK,
        '/workspace',
      );
      expect(result.ok).toBe(true);
      if (result.ok) {
        expect(result.value.request.cwd).toBe('/workspace');
      }
    });

    it('normalizes . in cwd', () => {
      const result = resolveRunRequest(
        { alias: 'maven', kind: 'BUILD', command: ['mvn'], cwd: '/workspace/./sub' },
        STACK,
        '/workspace',
      );
      expect(result.ok).toBe(true);
      if (result.ok) {
        expect(result.value.request.cwd).toBe('/workspace/sub');
      }
    });

    it('normalizes multiple slashes in cwd', () => {
      const result = resolveRunRequest(
        { alias: 'maven', kind: 'BUILD', command: ['mvn'], cwd: '/workspace//sub' },
        STACK,
        '/workspace',
      );
      expect(result.ok).toBe(true);
      if (result.ok) {
        expect(result.value.request.cwd).toBe('/workspace/sub');
      }
    });

    it('accepts cwd at workspace root', () => {
      const result = resolveRunRequest(
        { alias: 'maven', kind: 'BUILD', command: ['mvn'], cwd: '/workspace' },
        STACK,
        '/workspace',
      );
      expect(result.ok).toBe(true);
      if (result.ok) {
        expect(result.value.request.cwd).toBe('/workspace');
      }
    });

    it('accepts cwd inside workspace', () => {
      const result = resolveRunRequest(
        { alias: 'maven', kind: 'BUILD', command: ['mvn'], cwd: '/workspace/sub/dir' },
        STACK,
        '/workspace',
      );
      expect(result.ok).toBe(true);
      if (result.ok) {
        expect(result.value.request.cwd).toBe('/workspace/sub/dir');
      }
    });

    it('workdir is toolchain workdir when cwd is workspace root', () => {
      const result = resolveRunRequest(
        { alias: 'gradle', kind: 'BUILD', command: ['gradle'], cwd: '/workspace' },
        STACK,
        '/workspace',
      );
      expect(result.ok).toBe(true);
      if (result.ok) {
        expect(result.value.workdir).toBe('/home/tpi');
      }
    });

    it('workdir includes relative path inside workspace', () => {
      const result = resolveRunRequest(
        { alias: 'gradle', kind: 'BUILD', command: ['gradle'], cwd: '/workspace/sub' },
        STACK,
        '/workspace',
      );
      expect(result.ok).toBe(true);
      if (result.ok) {
        expect(result.value.workdir).toBe('/home/tpi/sub');
      }
    });
  });

  describe('component workdir (v2)', () => {
    const limits = { cpus: 1, memoryMb: 512, timeoutSec: 30, pids: 64 };
    const parsed = parseStack({
      schemaVersion: 2,
      toolchains: [
        {
          alias: 'api-a',
          image: `maven@${DIGEST}`,
          workdir: '/workspace/components/api-a',
          kinds: ['BUILD', 'RUN'],
          runnerProfile: 'maven',
          component: { function: 'BACKEND', mode: 'CONSOLE' },
          limits,
        },
        {
          alias: 'api-b',
          image: `maven@${DIGEST}`,
          workdir: '/workspace/components/api-b',
          kinds: ['BUILD', 'RUN'],
          runnerProfile: 'maven',
          component: { function: 'BACKEND', mode: 'CONSOLE' },
          limits,
        },
      ],
    });
    if (!parsed.ok) throw new Error('bad v2 fixture');
    const V2 = parsed.value;
    const run = (alias: string, cwd: string) =>
      resolveRunRequest(
        { alias, kind: 'BUILD', command: ['mvn', 'package'], cwd },
        V2,
        '/workspace',
      );

    it('starts in the folder of the component, not under the toolchain workdir twice', () => {
      const result = run('api-a', '/workspace/components/api-a/src');
      expect(result.ok && result.value.workdir).toBe('/workspace/components/api-a/src');
      const root = run('api-b', '/workspace/components/api-b');
      expect(root.ok && root.value.workdir).toBe('/workspace/components/api-b');
    });

    // The workspace root is no longer refused: it starts the run in the component folder instead.
    it.each(['/workspace/components/api-b', '/workspace/components/api-abc'])(
      'refuses %s for a component that lives elsewhere',
      (cwd) => {
        const result = run('api-a', cwd);
        expect(result.ok).toBe(false);
        if (!result.ok) {
          expect(result.error.code).toBe('cwd-outside-workspace');
          expect(result.error.message).toContain('/workspace/components/api-a');
        }
      },
    );

    it('refuses a path that climbs out of the component', () => {
      const result = run('api-a', '/workspace/components/api-a/../api-b');
      expect(result.ok).toBe(false);
    });
  });

  describe('shim aliases (v2)', () => {
    const resolve = (
      alias: string,
      command: readonly string[],
      cwd: string,
      stack: Stack = V2_STACK,
    ) => resolveRunRequest({ alias, kind: 'BUILD', command, cwd }, stack, '/workspace');
    const accepted = (alias: string, command: readonly string[], cwd: string, stack?: Stack) => {
      const result = resolve(alias, command, cwd, stack);
      if (!result.ok) throw new Error(`unexpected ${result.error.code}: ${result.error.message}`);
      return result.value;
    };
    const rejected = (alias: string, command: readonly string[], cwd: string, stack?: Stack) => {
      const result = resolve(alias, command, cwd, stack);
      if (result.ok) throw new Error(`unexpected acceptance as "${result.value.request.alias}"`);
      return result.error;
    };

    it('1. resolves the dotnet shim to the only dotnet component', () => {
      const value = accepted('dotnet', ['dotnet', 'build'], '/workspace');
      expect(value.request.alias).toBe('api');
      expect(value.toolchain.alias).toBe('api');
      expect(value.request.cwd).toBe('/workspace/components/api');
      expect(value.workdir).toBe('/workspace/components/api');
    });

    it('2. keeps a cwd already inside the component folder verbatim', () => {
      const value = accepted('dotnet', ['dotnet', 'build'], '/workspace/components/api/src');
      expect(value.request.alias).toBe('api');
      expect(value.toolchain.alias).toBe('api');
      expect(value.request.cwd).toBe('/workspace/components/api/src');
      expect(value.workdir).toBe('/workspace/components/api/src');
    });

    it('3. still refuses a cwd outside the resolved component', () => {
      const error = rejected('dotnet', ['dotnet', 'build'], '/workspace/frontend');
      expect(error.code).toBe('cwd-outside-workspace');
      expect(error.message).toContain('/workspace/components/api');
    });

    it('4. resolves the node shim to the only node component', () => {
      const value = accepted('node', ['npm', 'start'], '/workspace');
      expect(value.request.alias).toBe('web');
      expect(value.toolchain.alias).toBe('web');
      expect(value.request.cwd).toBe('/workspace/frontend');
      expect(value.workdir).toBe('/workspace/frontend');
    });

    it('5. resolves the maven shim to the only maven component', () => {
      const value = accepted('maven', ['mvn', 'spring-boot:run'], '/workspace');
      expect(value.request.alias).toBe('core');
      expect(value.toolchain.alias).toBe('core');
      expect(value.request.cwd).toBe('/workspace/components/core');
      expect(value.workdir).toBe('/workspace/components/core');
    });

    it('6. rejects an ambiguous shim alias from the root naming every candidate with its folder', () => {
      const error = rejected('dotnet', ['dotnet', 'build'], '/workspace', AMBIGUOUS_V2_STACK);
      expect(error.code).toBe('unknown-alias');
      expect(error.message).toBe(
        'Toolchain "dotnet" is not declared and 2 components run that profile: run it inside the folder of one of api (/workspace/components/api), worker (/workspace/components/worker).',
      );
    });

    it('6a. resolves an ambiguous shim to the component whose folder is the cwd', () => {
      const value = accepted('npm', ['npm', 'ci'], '/workspace/web', TWO_FRONTENDS_V2_STACK);
      expect(value.request.alias).toBe('angular-frontend');
      expect(value.toolchain.alias).toBe('angular-frontend');
      expect(value.request.cwd).toBe('/workspace/web');
      expect(value.workdir).toBe('/workspace/web');
    });

    it('6b. resolves an ambiguous shim from a sub-folder of a component', () => {
      const value = accepted(
        'node',
        ['npm', 'ci'],
        '/workspace/frontend/src',
        TWO_FRONTENDS_V2_STACK,
      );
      expect(value.request.alias).toBe('web');
      expect(value.toolchain.alias).toBe('web');
      expect(value.request.cwd).toBe('/workspace/frontend/src');
      expect(value.workdir).toBe('/workspace/frontend/src');
    });

    it('6c. rejects an ambiguous shim from the workspace root naming both folders', () => {
      const error = rejected('npm', ['npm', 'ci'], '/workspace', TWO_FRONTENDS_V2_STACK);
      expect(error.code).toBe('unknown-alias');
      expect(error.message).toBe(
        'Toolchain "npm" is not declared and 2 components run that profile: run it inside the folder of one of web (/workspace/frontend), angular-frontend (/workspace/web).',
      );
    });

    it('6d. never matches a sibling folder that only shares a name prefix', () => {
      const error = rejected('npm', ['npm', 'ci'], '/workspace/webapp', TWO_FRONTENDS_V2_STACK);
      expect(error.code).toBe('unknown-alias');
      expect(error.message).toContain('angular-frontend (/workspace/web)');
    });

    it('6e. keeps a single candidate resolving from the root with the other shims of that stack', () => {
      const value = accepted('dotnet', ['dotnet', 'build'], '/workspace', TWO_FRONTENDS_V2_STACK);
      expect(value.request.alias).toBe('api');
      expect(value.request.cwd).toBe('/workspace/components/api');
    });

    it('7. gives a declared alias precedence over the shim fallback', () => {
      const value = accepted('dotnet', ['dotnet', 'build'], '/workspace', DECLARED_SHIM_V2_STACK);
      expect(value.request.alias).toBe('dotnet');
      expect(value.toolchain.alias).toBe('dotnet');
      expect(value.request.cwd).toBe('/workspace/components/legacy-dotnet');
      expect(value.workdir).toBe('/workspace/components/legacy-dotnet');
    });

    it('8. keeps a v1 stack matching exactly, with no remap', () => {
      const value = accepted('maven', ['mvn', 'clean'], '/workspace', STACK);
      expect(value.request.alias).toBe('maven');
      expect(value.toolchain.alias).toBe('maven');
      expect(value.request.cwd).toBe('/workspace');
      expect(value.workdir).toBe('/workspace');
    });

    it('9. never falls back on a v1 stack', () => {
      const error = rejected('dotnet', ['dotnet', 'build'], '/workspace', STACK);
      expect(error.code).toBe('unknown-alias');
      expect(error.message).toContain('dotnet');
    });

    it('10. starts a declared component run from the workspace root in its own folder', () => {
      const value = accepted('api', ['dotnet', 'build'], '/workspace');
      expect(value.request.alias).toBe('api');
      expect(value.toolchain.alias).toBe('api');
      expect(value.request.cwd).toBe('/workspace/components/api');
      expect(value.workdir).toBe('/workspace/components/api');
    });

    it('11. refuses an alias that is not one of the IDE shims', () => {
      const error = rejected('gradle', ['gradle', 'build'], '/workspace');
      expect(error.code).toBe('unknown-alias');
      expect(error.message).toContain('gradle');
    });

    it('12. matches a shim alias case-insensitively', () => {
      const value = accepted('DOTNET', ['dotnet', 'build'], '/workspace');
      expect(value.request.alias).toBe('api');
      expect(value.toolchain.alias).toBe('api');
      expect(value.request.cwd).toBe('/workspace/components/api');
      expect(value.workdir).toBe('/workspace/components/api');
    });
  });

  describe('components addressed by id (assistant, two components of one profile)', () => {
    const TWO_BACKENDS: Stack = {
      ...V2_STACK,
      toolchains: [
        { ...V2_CORE, alias: 'orders', workdir: '/workspace/components/orders' },
        { ...V2_CORE, alias: 'billing', workdir: '/workspace/components/billing' },
        V2_WEB,
      ],
    };
    const run = (alias: string, command: string[], launchedBy?: string, stack = TWO_BACKENDS) =>
      resolveRunRequest(
        { alias, kind: 'RUN', command, cwd: '/workspace', ...(launchedBy ? { launchedBy } : {}) },
        stack,
        '/workspace',
      );

    it('runs each component of the same profile by its own id', () => {
      for (const id of ['orders', 'billing']) {
        const result = run(id, ['mvn', 'spring-boot:run'], 'AGENT');
        expect(result.ok && result.value.request.alias).toBe(id);
        expect(result.ok && result.value.workdir).toBe(`/workspace/components/${id}`);
      }
    });

    it('keeps the profile alias ambiguous from the workspace root, naming every candidate', () => {
      const result = run('maven', ['mvn', 'test']);
      expect(!result.ok && result.error.code).toBe('unknown-alias');
      expect(!result.ok && result.error.message).toContain('orders (/workspace/components/orders)');
      expect(!result.ok && result.error.message).toContain(
        'billing (/workspace/components/billing)',
      );
    });

    it('lists the component ids when the id is unknown', () => {
      const result = run('payments', ['mvn', 'test']);
      expect(!result.ok && result.error.message).toContain('Components: orders, billing, web.');
    });

    it('refuses an assistant run whose tool is not the profile of the component', () => {
      const result = run('web', ['mvn', 'test'], 'AGENT');
      expect(!result.ok && result.error.code).toBe('invalid-request');
      expect(!result.ok && result.error.message).toContain('tpi-run web -- <npm command>');
      expect(run('web', ['npm', 'test'], 'AGENT').ok).toBe(true);
      // The student's own terminal is never restricted this way.
      expect(run('web', ['mvn', 'test']).ok).toBe(true);
    });
  });

  describe('runs of the assistant through a shim alias (the common path, one component per profile)', () => {
    const asAgent = (alias: string, command: string[], stack: Stack, cwd = '/workspace') =>
      resolveRunRequest(
        { alias, kind: 'BUILD', command, cwd, launchedBy: 'AGENT' },
        stack,
        '/workspace',
      );

    it.each([
      ['maven', ['mvn', 'test'], 'core'],
      ['node', ['npm', 'test'], 'web'],
      ['dotnet', ['dotnet', 'build'], 'api'],
    ])('resolves %s to its only component and keeps the AGENT hint', (alias, command, id) => {
      const result = asAgent(alias, command, V2_STACK);
      expect(result.ok && result.value.request.alias).toBe(id);
      expect(result.ok && result.value.request.launchedBy).toBe('AGENT');
    });

    it('keeps the v1 aliases working for the assistant', () => {
      const result = asAgent('maven', ['mvn', 'clean'], STACK);
      expect(result.ok && result.value.request.alias).toBe('maven');
    });

    it('resolves an ambiguous shim by the cwd, as for the student', () => {
      const stack: Stack = {
        ...V2_STACK,
        toolchains: [
          { ...V2_CORE, alias: 'orders', workdir: '/workspace/components/orders' },
          { ...V2_CORE, alias: 'billing', workdir: '/workspace/components/billing' },
        ],
      };
      const result = asAgent('maven', ['mvn', 'test'], stack, '/workspace/components/billing');
      expect(result.ok && result.value.request.alias).toBe('billing');
    });
  });

  describe('constants', () => {
    it('MAX_COMMAND_ARGS is 64', () => {
      expect(MAX_COMMAND_ARGS).toBe(64);
    });

    it('MAX_ARG_LENGTH is 4096', () => {
      expect(MAX_ARG_LENGTH).toBe(4096);
    });
  });

  describe('v1 toolchain whose workdir is a folder of the workspace (BUG-V2-WA2-24)', () => {
    const FOLDER_STACK: Stack = {
      schemaVersion: 1,
      toolchains: [
        {
          alias: 'maven',
          kinds: ['BUILD', 'RUN', 'TEST'],
          workdir: '/workspace/components/api',
          image: `maven@${DIGEST}`,
          limits: LIMITS,
        },
      ],
      services: [],
      ports: [],
      network: { egress: 'ALLOWLIST', hosts: [] },
    };
    const run = (cwd: string) =>
      resolveRunRequest(
        { alias: 'maven', kind: 'BUILD', command: ['mvn', 'test'], cwd },
        FOLDER_STACK,
        '/workspace',
      );

    it.each([
      ['/workspace', '/workspace/components/api'],
      ['/workspace/components/api', '/workspace/components/api'],
      ['/workspace/components/api/src', '/workspace/components/api/src'],
    ])('runs from %s in %s, never under components/api twice', (cwd, workdir) => {
      const result = run(cwd);
      expect(result.ok && result.value.workdir).toBe(workdir);
    });

    it('shares the workspace volume only for a component or a folder of the workspace', () => {
      const [maven] = FOLDER_STACK.toolchains;
      if (maven === undefined) throw new Error('fixture');
      expect(sharesWorkspaceVolume(maven)).toBe(true);
      expect(sharesWorkspaceVolume({ ...maven, workdir: '/workspace' })).toBe(false);
      expect(sharesWorkspaceVolume({ ...maven, workdir: '/home/tpi' })).toBe(false);
      expect(sharesWorkspaceVolume(V2_API)).toBe(true);
    });
  });

  describe('tool names as aliases', () => {
    it.each(['mvn', 'MVN'])('resolves "%s" to the only Maven component', (alias) => {
      const result = resolveRunRequest(
        { alias, kind: 'BUILD', command: ['mvn', 'test'], cwd: '/workspace' },
        V2_STACK,
        '/workspace',
      );
      expect(result.ok && result.value.request.alias).toBe('core');
    });

    it('resolves npm and npx to the node component and mvn to a declared v1 maven alias', () => {
      const npm = resolveRunRequest(
        { alias: 'npm', kind: 'BUILD', command: ['npm', 'ci'], cwd: '/workspace' },
        V2_STACK,
        '/workspace',
      );
      expect(npm.ok && npm.value.request.alias).toBe('web');
      const v1 = resolveRunRequest(
        { alias: 'mvn', kind: 'BUILD', command: ['mvn', 'test'], cwd: '/workspace' },
        STACK,
        '/workspace',
      );
      expect(v1.ok && v1.value.request.alias).toBe('maven');
    });

    it('still rejects an unrelated alias', () => {
      const result = resolveRunRequest(
        { alias: 'ant', kind: 'BUILD', command: ['ant'], cwd: '/workspace' },
        V2_STACK,
        '/workspace',
      );
      expect(!result.ok && result.error.code).toBe('unknown-alias');
    });
  });
});
