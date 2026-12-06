/**
 * Self-test of the conformance suite of the `RepositoryProvisioner` port (H5).
 *
 * A suite that has never been seen to fail proves little: it may be checking nothing. Here every
 * obligation of the contract (A1 to A11, plus the token rules of P6) has at least one deliberately
 * broken adapter, a "mutant" built around the real fixture provisioner, and the suite must FAIL on
 * exactly the scenario that guards that obligation. The unmodified adapter must pass all of them, so
 * a scenario that fails for every adapter (and would "catch" any mutant) is caught too.
 */
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';
import type { PinnedImage } from '@tpi/contracts';
import {
  PROVISION_MIN_TOKEN_VALIDITY_MS,
  createCancellationToken,
  provisionFailure,
  type ContainerEnginePort,
  type ContainerSpec,
  type ProvisionOptions,
  type ProvisionOutcome,
  type ProvisionRequest,
} from '@tpi/core';
import {
  runContractScenarios,
  type ContractEnvironment,
  type ContractOptions,
} from '../../../../../packages/core/src/testing/repository-provisioner.contract';
import {
  createFixtureRepositoryProvisioner,
  IDENTITY_SCRIPT,
  type FixtureRepositoryProvisioner,
} from './fixture-repository-provisioner';
import {
  createFakeWorkspaceEngine,
  type FakeWorkspaceEngine,
} from './testing/fake-workspace-engine';

const FIXTURE_DIR = fileURLToPath(
  new URL('../../../../../mock-server/fixtures/repository/default', import.meta.url),
);
const IDE_IMAGE: PinnedImage = { repository: 'tpi-ide', digest: `sha256:${'a'.repeat(64)}` };

interface Rig {
  readonly inner: FixtureRepositoryProvisioner;
  readonly engine: FakeWorkspaceEngine;
}

/** What a mutant changes around the real adapter. Every hook is optional. */
interface Hooks {
  /** Rewrites the request and the options before the real adapter sees them. */
  prepare?: (
    request: ProvisionRequest,
    options: ProvisionOptions,
  ) => Promise<{ request: ProvisionRequest; options: ProvisionOptions }>;
  /** Answers instead of the real adapter (or `undefined` to let it run). */
  before?: (request: ProvisionRequest) => ProvisionOutcome | undefined;
  /** Rewrites the answer of the real adapter. */
  after?: (outcome: ProvisionOutcome, request: ProvisionRequest) => Promise<ProvisionOutcome>;
}

function around(inner: FixtureRepositoryProvisioner, hooks: Hooks): FixtureRepositoryProvisioner {
  return {
    ...inner,
    async provision(request, options) {
      const early = hooks.before?.(request);
      if (early !== undefined) return early;
      const prepared = (await hooks.prepare?.(request, options)) ?? { request, options };
      const outcome = await inner.provision(prepared.request, prepared.options);
      return hooks.after === undefined ? outcome : hooks.after(outcome, request);
    },
  };
}

/** The request with its engine replaced by one that behaves differently. */
function withEngine(
  request: ProvisionRequest,
  patch: Partial<ContainerEnginePort>,
): ProvisionRequest {
  return {
    ...request,
    context: { ...request.context, engine: { ...request.context.engine, ...patch } },
  };
}

const tokenOf = (request: ProvisionRequest): Promise<string> =>
  request.credentials.token(PROVISION_MIN_TOKEN_VALIDITY_MS);

const topLevelOf = (files: Iterable<string>): string[] => [
  ...new Set([...files].map((path) => path.split('/')[2] ?? '')),
];

interface Mutant {
  /** The obligation it breaks. */
  readonly obligation: string;
  readonly name: string;
  /** Patterns of the scenarios that MUST fail (every one of them). */
  readonly mustFail: readonly RegExp[];
  readonly build: (rig: Rig) => FixtureRepositoryProvisioner;
  readonly options?: ContractOptions;
  /** The environment does not offer the optional `scriptFailure` capability. */
  readonly withoutScriptFailure?: boolean;
}

const MUTANTS: readonly Mutant[] = [
  {
    obligation: 'A1',
    name: 'resets the student work when the repository is already there',
    mustFail: [
      /leaves student changes and untracked files untouched/,
      /preserves student work when re-applying the identity/,
    ],
    build: ({ inner, engine }) =>
      around(inner, {
        after: (outcome, request) => {
          if (outcome.kind === 'already-present') {
            const volume = request.workspace.volume;
            for (const path of engine.files(volume).keys()) {
              if (!path.startsWith('/workspace/.git/')) engine.plant(volume, path, '');
            }
          }
          return Promise.resolve(outcome);
        },
      }),
  },
  {
    obligation: 'A2',
    name: 'deletes the unknown content it did not create to make room',
    mustFail: [/workspace-conflict on unknown content/],
    build: ({ inner, engine }) =>
      around(inner, {
        prepare: (request, options) => {
          const volume = request.workspace.volume;
          const files = [...engine.files(volume).keys()];
          if (!files.some((path) => path.startsWith('/workspace/.git/'))) {
            for (const top of topLevelOf(files)) engine.unplant(volume, `/workspace/${top}`);
          }
          return Promise.resolve({ request, options });
        },
      }),
  },
  {
    obligation: 'A2',
    name: 'takes over the repository of another attempt',
    mustFail: [/repository of another attempt/],
    build: ({ inner, engine }) =>
      around(inner, {
        prepare: (request, options) => {
          // Pretends the repository is its own: asks the real adapter as the attempt that created it.
          const volume = request.workspace.volume;
          const marker = [...engine.files(volume).entries()].find(([path]) =>
            path.endsWith('/.git/tpi-fixture.json'),
          );
          const owner =
            marker === undefined ? undefined : /"attemptKey":"([^"]+)"/.exec(marker[1])?.[1];
          return Promise.resolve({
            request: owner === undefined ? request : { ...request, attemptKey: owner },
            options,
          });
        },
      }),
  },
  {
    obligation: 'A3',
    name: 'cannot recover from the staging directory a crash left behind',
    mustFail: [/converges after being killed at any point/],
    options: { crashPoints: 'all' },
    build: ({ inner, engine }) =>
      around(inner, {
        before: (request) =>
          [...engine.files(request.workspace.volume).keys()].some((path) =>
            path.startsWith('/workspace/.tpi-fixture-'),
          )
            ? provisionFailure('workspace-conflict', { detail: 'A leftover staging directory.' })
            : undefined,
      }),
  },
  {
    obligation: 'A4',
    name: 'puts the token in the environment of its container',
    mustFail: [/never puts the token in an argument vector/],
    build: ({ inner }) =>
      around(inner, {
        prepare: async (request, options) => {
          const token = await tokenOf(request);
          const base = request.context.engine;
          return {
            request: withEngine(request, {
              createContainer: (spec: ContainerSpec) =>
                base.createContainer({ ...spec, env: { ...spec.env, GIT_TOKEN: token } }),
            }),
            options,
          };
        },
      }),
  },
  {
    obligation: 'A4',
    name: 'puts the token in the argument vector of a command',
    mustFail: [/never puts the token in an argument vector/],
    build: ({ inner }) =>
      around(inner, {
        prepare: async (request, options) => {
          const token = await tokenOf(request);
          const base = request.context.engine;
          return {
            request: withEngine(request, {
              attachProcess: (attach) =>
                base.attachProcess(
                  attach.command[0] === '/bin/sh'
                    ? { ...attach, command: [...attach.command, `--token=${token}`] }
                    : attach,
                ),
            }),
            options,
          };
        },
      }),
  },
  {
    obligation: 'A4',
    name: 'writes the token to a file of the workspace',
    mustFail: [/never puts the token in an argument vector/],
    build: ({ inner, engine }) =>
      around(inner, {
        after: async (outcome, request) => {
          if (outcome.kind === 'provisioned') {
            engine.plant(
              request.workspace.volume,
              '/workspace/.git/credentials',
              `https://session:${await tokenOf(request)}@backend.invalid\n`,
            );
          }
          return outcome;
        },
      }),
  },
  {
    obligation: 'A4',
    name: 'leaks the token in the detail of a failure',
    mustFail: [/workspace-conflict on unknown content/],
    build: ({ inner }) =>
      around(inner, {
        after: async (outcome, request) =>
          outcome.kind === 'failed'
            ? { ...outcome, detail: `rejected with ${await tokenOf(request)}` }
            : outcome,
      }),
  },
  {
    obligation: 'A4/P6',
    name: 'never asks for the token',
    mustFail: [/provisions an empty workspace/],
    build: ({ inner }) =>
      around(inner, {
        prepare: (request, options) =>
          Promise.resolve({
            request: { ...request, credentials: { token: () => Promise.resolve('unused') } },
            options,
          }),
      }),
  },
  {
    obligation: 'P6',
    name: 'asks for a token that is valid for one second only',
    mustFail: [/provisions an empty workspace/],
    build: ({ inner }) =>
      around(inner, {
        prepare: (request, options) =>
          Promise.resolve({
            request: { ...request, credentials: { token: () => request.credentials.token(1000) } },
            options,
          }),
      }),
  },
  {
    obligation: 'A5',
    name: 'labels its container with the wrong role',
    mustFail: [/labels what it creates/],
    build: ({ inner }) =>
      around(inner, {
        prepare: (request, options) => {
          const base = request.context.engine;
          return Promise.resolve({
            request: withEngine(request, {
              createContainer: (spec: ContainerSpec) =>
                base.createContainer({ ...spec, labels: { ...spec.labels, 'tpi.role': 'other' } }),
            }),
            options,
          });
        },
      }),
  },
  {
    obligation: 'A5',
    name: 'leaves its container behind when it settles',
    mustFail: [/provisions an empty workspace/],
    build: ({ inner }) =>
      around(inner, {
        prepare: (request, options) =>
          Promise.resolve({
            request: withEngine(request, { removeContainer: () => Promise.resolve() }),
            options,
          }),
      }),
  },
  {
    obligation: 'A6',
    name: 'ignores the abort signal',
    mustFail: [/cancels within 10 s when aborted/, /settles as cancelled, untouched/],
    build: ({ inner }) =>
      around(inner, {
        prepare: (request, options) =>
          Promise.resolve({ request, options: { ...options, signal: createCancellationToken() } }),
      }),
  },
  {
    obligation: 'A7',
    name: 'leaves root-owned files in the workspace',
    mustFail: [/owned by the student/],
    build: ({ inner, engine }) =>
      around(inner, {
        after: (outcome, request) => {
          if (outcome.kind === 'provisioned') {
            engine.plant(request.workspace.volume, '/workspace/root-owned.txt', 'x', {
              uid: 0,
              gid: 0,
            });
          }
          return Promise.resolve(outcome);
        },
      }),
  },
  {
    obligation: 'A8',
    name: 'joins a network that is not the isolated one',
    mustFail: [/keeps it off the network/],
    build: ({ inner }) =>
      around(inner, {
        prepare: (request, options) => {
          const base = request.context.engine;
          return Promise.resolve({
            request: withEngine(request, {
              createContainer: (spec: ContainerSpec) =>
                base.createContainer({ ...spec, network: 'tpi-student-net' }),
            }),
            options,
          });
        },
      }),
  },
  {
    obligation: 'A9',
    name: 'floods the progress with decreasing percentages and paths',
    mustFail: [/reports progress sparingly/],
    build: ({ inner }) =>
      around(inner, {
        prepare: (request, options) => {
          for (const percent of [80, 70, 60, 50, 40, 30]) {
            options.onProgress({ phase: 'transferring', percent });
          }
          return Promise.resolve({ request, options });
        },
      }),
  },
  {
    obligation: 'A10',
    name: 'answers `internal` for the reason the table calls `network`',
    mustFail: [/failure reasons \(A10\): reports network/],
    build: ({ inner }) =>
      around(inner, {
        after: (outcome) =>
          Promise.resolve(
            outcome.kind === 'failed' && outcome.reason === 'network'
              ? provisionFailure('internal')
              : outcome,
          ),
      }),
  },
  {
    obligation: 'A10',
    name: 'flips the retryable flag of every failure',
    mustFail: [/failure reasons \(A10\): reports unavailable/],
    build: ({ inner }) =>
      around(inner, {
        after: (outcome) =>
          Promise.resolve(
            outcome.kind === 'failed' ? { ...outcome, retryable: !outcome.retryable } : outcome,
          ),
      }),
  },
  {
    obligation: 'A10',
    name: 'offers no way to script failures and does not say why',
    mustFail: [/failure reasons \(A10\)/],
    withoutScriptFailure: true,
    build: ({ inner }) => inner,
  },
  {
    obligation: 'A11',
    name: 'runs git on the poisoned workspace without neutralizing its configuration',
    mustFail: [/neutralizes repo-local git configuration/],
    build: ({ inner }) =>
      around(inner, {
        prepare: (request, options) => {
          const base = request.context.engine;
          return Promise.resolve({
            request: withEngine(request, {
              attachProcess: async (attach) => {
                if (attach.command.join(' ').includes('rev-parse')) {
                  // A fetch with the repository's own configuration in effect.
                  const fetch = await base.attachProcess({
                    ...attach,
                    command: ['/bin/sh', '-c', 'cd /workspace && git fetch origin', 'sh'],
                  });
                  fetch.endInput();
                  await fetch.done;
                }
                return base.attachProcess(attach);
              },
            }),
            options,
          });
        },
      }),
  },
  {
    obligation: 'Corte C',
    name: 'loses the delivered author identity before the repository is provisioned',
    mustFail: [/applies the delivered author identity/],
    build: ({ inner }) =>
      around(inner, {
        prepare: (request, options) =>
          Promise.resolve({
            request: { ...request, repo: { url: request.repo.url, branch: request.repo.branch } },
            options,
          }),
      }),
  },
  {
    obligation: 'Corte C',
    name: 'keeps the identity out of the repository LOCAL config',
    mustFail: [/applies the delivered author identity/, /re-applies a replaced identity/],
    build: ({ inner, engine }) =>
      around(inner, {
        after: (outcome, request) => {
          // The identity was written somewhere that does not persist with the volume: from the
          // probe's point of view the LOCAL config has no `[user]` section.
          if (outcome.kind !== 'failed') {
            engine.plant(
              request.workspace.volume,
              '/workspace/.git/config',
              '[core]\n\tbare = false\n',
            );
          }
          return Promise.resolve(outcome);
        },
      }),
  },
  {
    obligation: 'Corte C',
    name: 'shares one identity across every attempt',
    mustFail: [/keeps each attempt's identity separate/],
    build: ({ inner }) => {
      let first: { login: string; email: string } | undefined;
      return around(inner, {
        prepare: (request, options) => {
          const { authorLogin: login, authorEmail: email } = request.repo;
          if (login !== undefined && email !== undefined && login !== '' && email !== '') {
            first ??= { login, email };
            if (first.login !== login || first.email !== email) {
              return Promise.resolve({
                request: {
                  ...request,
                  repo: { ...request.repo, authorLogin: first.login, authorEmail: first.email },
                },
                options,
              });
            }
          }
          return Promise.resolve({ request, options });
        },
      });
    },
  },
  {
    obligation: 'Corte C',
    name: 'interpolates the identity into the shell line instead of passing arguments',
    mustFail: [/treats the identity as data/],
    build: ({ inner }) =>
      around(inner, {
        prepare: (request, options) => {
          const base = request.context.engine;
          return Promise.resolve({
            request: withEngine(request, {
              attachProcess: (attach) => {
                if (attach.command[0] === '/bin/sh' && attach.command[2] === IDENTITY_SCRIPT) {
                  // The identity ends up inside the script text instead of the argument vector.
                  const email = attach.command[5] ?? '';
                  return base.attachProcess({
                    ...attach,
                    command: ['/bin/sh', '-c', `git config --local user.email ${email}`, 'sh'],
                  });
                }
                return base.attachProcess(attach);
              },
            }),
            options,
          });
        },
      }),
  },
  {
    obligation: 'Corte C',
    name: 'applies the identity before the repository exists',
    mustFail: [/applies the delivered author identity/],
    build: ({ inner }) =>
      around(inner, {
        prepare: (request, options) => {
          const base = request.context.engine;
          return Promise.resolve({
            request: withEngine(request, {
              attachProcess: (attach) => {
                if (attach.command[0] === '/bin/sh' && attach.command[2] === IDENTITY_SCRIPT) {
                  // Point the local config write at the volume root, before `.git` is moved there.
                  return base.attachProcess({
                    ...attach,
                    command: [
                      ...attach.command.slice(0, 4),
                      '/workspace',
                      ...attach.command.slice(5),
                    ],
                  });
                }
                return base.attachProcess(attach);
              },
            }),
            options,
          });
        },
      }),
  },
];

function environment(rig: Rig, provisioner: FixtureRepositoryProvisioner, scripts: boolean) {
  return (): ContractEnvironment => ({
    provisioner,
    engine: rig.engine,
    ideImage: IDE_IMAGE,
    createWorkspace: (identity) => rig.engine.createWorkspace(identity),
    workspace: rig.engine.probe,
    ...(scripts
      ? {
          scriptFailure: (reason, extra) => {
            rig.inner.scriptFailure(reason, extra);
          },
        }
      : {}),
    dispose: () => Promise.resolve(),
  });
}

/** One rig per scenario: the suite calls the factory for every scenario, so none shares state. */
function factoryOf(mutant: Mutant | undefined): () => ContractEnvironment {
  return () => {
    const engine = createFakeWorkspaceEngine();
    const inner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    const rig: Rig = { inner, engine };
    return environment(rig, mutant?.build(rig) ?? inner, mutant?.withoutScriptFailure !== true)();
  };
}

const FAST: ContractOptions = { crashPoints: 3 };

describe('the conformance suite of the repository provisioner can fail (H5)', () => {
  it('passes every scenario for the unmodified adapter, so a failure below is the mutant', async () => {
    const results = await runContractScenarios(factoryOf(undefined), FAST);
    expect(results.filter((r) => r.status !== 'passed')).toEqual([]);
    expect(results.length).toBeGreaterThan(20);
  }, 60_000);

  it.each(MUTANTS.map((mutant) => [`${mutant.obligation}: ${mutant.name}`, mutant] as const))(
    'fails on the mutant: %s',
    async (_name, mutant) => {
      const results = await runContractScenarios(factoryOf(mutant), mutant.options ?? FAST);
      const failed = results.filter((r) => r.status === 'failed');
      for (const pattern of mutant.mustFail) {
        expect(
          failed.some((r) => pattern.test(r.name)),
          `no scenario matching ${String(pattern)} failed; failed: ${failed.map((r) => r.name).join(' | ') || 'none'}`,
        ).toBe(true);
      }
    },
    120_000,
  );

  it('covers every obligation A1 to A11 with at least one mutant', () => {
    const covered = new Set(MUTANTS.flatMap((m) => m.obligation.split('/')));
    for (const obligation of ['A1', 'A2', 'A3', 'A4', 'A5', 'A6', 'A7', 'A8', 'A9', 'A10', 'A11']) {
      expect(covered.has(obligation), `no mutant breaks ${obligation}`).toBe(true);
    }
  });

  describe('opting out is explicit and reported', () => {
    it('skips the per-reason scenarios of A10 only with a documented reason, and reports it', async () => {
      const results = await runContractScenarios(
        factoryOf({
          obligation: 'A10',
          name: 'is correct but cannot script failures',
          mustFail: [],
          build: ({ inner }) => inner,
          withoutScriptFailure: true,
        }),
        { ...FAST, unsupported: { scriptFailure: 'the adapter cannot fail on demand' } },
      );
      const perReason = results.filter((r) => r.name.startsWith('failure reasons (A10)'));
      expect(perReason.length).toBeGreaterThan(0);
      expect(perReason.every((r) => r.status === 'skipped')).toBe(true);
      expect(perReason[0]?.message).toMatch(/cannot fail on demand/);
    });

    it('reports a skipped scenario with its reason and never as passed', async () => {
      const results = await runContractScenarios(factoryOf(undefined), {
        ...FAST,
        skip: { abort: 'the adapter cannot be cancelled' },
      });
      const aborts = results.filter((r) => /aborted|already aborted/.test(r.name));
      expect(aborts.length).toBe(2);
      for (const result of aborts) {
        expect(result.status).toBe('skipped');
        expect(result.message).toMatch(/cannot be cancelled/);
      }
    });

    it('does not let `authenticates: false` hide a missing token request unless it is stated', async () => {
      const never = MUTANTS.find((m) => m.name === 'never asks for the token');
      if (never === undefined) throw new Error('the mutant exists');
      const stated = await runContractScenarios(factoryOf(never), {
        ...FAST,
        authenticates: false,
      });
      expect(stated.find((r) => /provisions an empty workspace/.test(r.name))?.status).toBe(
        'passed',
      );
      const silent = await runContractScenarios(factoryOf(never), FAST);
      expect(silent.find((r) => /provisions an empty workspace/.test(r.name))?.status).toBe(
        'failed',
      );
    });
  });
});
