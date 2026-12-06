// Drift guards for the Spanish student copy (phase 2).
//
// 1. The student-facing sources must not contain English-looking sentences. It is a HEURISTIC, on
//    purpose: a literal is "English" when it holds two or more words that exist in English and never
//    in Spanish (`the`, `is`, `your`, `could`, ...). Quoted commands/paths are removed first, and
//    literals inside developer-facing calls (`warn(...)`, `throw new ...`, `deny(...)`) are skipped:
//    logs, diagnostics and developer errors stay in English. Anything else that is English on purpose
//    goes in ALLOWED_ENGLISH below, with the reason.
// 2. Every catalog key the renderer uses exists.
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import {
  describeLinkRejection,
  describeLostReason,
  describePairingFailure,
  describeSetupFailure,
  describeSupervision,
  evaluateThresholds,
  DISPLAY_REMEDIATION,
  DISPLAY_REMEDIATION_ES,
  DISPLAY_REMEDIATION_NETWORK,
  DISPLAY_REMEDIATION_NETWORK_ES,
  SERVICE_NOT_AVAILABLE_MESSAGE,
  SESSION_ACTIVE_MESSAGE,
  SUPPORTED_ENGINES_TEXT,
  TUTOR_FAILURE_MESSAGES,
  UNPUSHED_WORK_WARNING,
  UNSUPPORTED_ENGINE_MESSAGE,
  type RequirementCheckId,
  type SessionLostReason,
  type SetupFailureClass,
} from '@tpi/core';
import { describe, expect, it } from 'vitest';
import { es, type MessageKey } from './es';

const root = (path: string): string =>
  fileURLToPath(new URL(`../../../../../${path}`, import.meta.url));
const read = (path: string): string => readFileSync(root(path), 'utf8');

// ---------------------------------------------------------------------------------------------
// The heuristic
// ---------------------------------------------------------------------------------------------

/** Words that are English and never Spanish. Two of them make a string English-looking. */
const ENGLISH_WORDS = new Set(
  (
    'the is are was were and your you not cannot could would should must will can does did has have ' +
    'this that these those with from when then into please try again before after because while ' +
    'there their been being which where what why how its our they them nothing something anything ' +
    'every each other more most than only also already still'
  ).split(' '),
);

/** Commands, paths and quoted UI labels are technical: they are not judged. */
function withoutTechnical(text: string): string {
  return text
    .replace(/"[^"]*"/g, ' ')
    .replace(/`[^`]*`/g, ' ')
    .replace(/<[^>]*>/g, ' ')
    .replace(/https?:\/\/\S+/g, ' ');
}

export function englishWords(text: string): string[] {
  const words =
    withoutTechnical(text)
      .toLowerCase()
      .match(/[a-z']+/g) ?? [];
  return [...new Set(words.filter((word) => ENGLISH_WORDS.has(word)))];
}

const looksEnglish = (text: string): boolean => englishWords(text).length >= 2;

describe('the heuristic itself', () => {
  it('flags short English labels such as Retry, Restart or Professor mode', () => {
    for (const label of ['Retry', 'Restart', 'Professor mode', 'Log out', 'Cancel']) {
      expect(isEnglishLabel(label), label).toBe(true);
    }
    for (const label of ['Reintentar', 'Reiniciar el entorno', 'Runner', 'Git', 'IDE', 'copy']) {
      expect(isEnglishLabel(label), label).toBe(false);
    }
  });

  it('flags English sentences and leaves Spanish and technical text alone', () => {
    expect(looksEnglish('Docker is not available. Install it and retry.')).toBe(true);
    expect(looksEnglish('Your session could not be saved.')).toBe(true);
    expect(looksEnglish('Docker no está disponible. Instalalo y volvé a revisar.')).toBe(false);
    expect(looksEnglish('Ejecutá "wsl --shutdown" y reiniciá Docker Desktop.')).toBe(false);
    expect(
      looksEnglish('Abrí Docker Desktop > Settings > Resources y elegí Apply & restart.'),
    ).toBe(false);
    expect(looksEnglish('IDE')).toBe(false);
  });
});

// ---------------------------------------------------------------------------------------------
// Extraction of string literals from source files
// ---------------------------------------------------------------------------------------------

/** Callees whose arguments are developer-facing (logs, diagnostics, programmer errors). */
const DEVELOPER_CALLS =
  /\b(?:warn|classification|onWarning\??\.?|throw\s+new\s+\w+|new\s+(?:Error|TypeError|RangeError)|log(?:ger)?\??\.\w+|console\.\w+)\s*\(/g;

/** Removes the balanced `( ... )` that starts at `open`, respecting string literals. */
function skipCall(source: string, open: number): number {
  let depth = 0;
  for (let i = open; i < source.length; i += 1) {
    const char = source[i];
    if (char === "'" || char === '"' || char === '`') {
      for (i += 1; i < source.length && source[i] !== char; i += 1) {
        if (source[i] === '\\') i += 1;
      }
    } else if (char === '(') depth += 1;
    else if (char === ')') {
      depth -= 1;
      if (depth === 0) return i + 1;
    }
  }
  return source.length;
}

function withoutDeveloperCalls(source: string): string {
  let out = '';
  let last = 0;
  for (const match of source.matchAll(DEVELOPER_CALLS)) {
    if (match.index < last) continue;
    out += source.slice(last, match.index);
    last = skipCall(source, match.index + match[0].length - 1);
  }
  return out + source.slice(last);
}

function withoutComments(source: string): string {
  return source.replace(/\/\*[\s\S]*?\*\//g, '').replace(/^\s*\/\/.*$/gm, '');
}

/** Every string/template literal of a source, with `${...}` removed. */
function literals(source: string): string[] {
  const found: string[] = [];
  const pattern = /'((?:[^'\\\n]|\\.)*)'|"((?:[^"\\\n]|\\.)*)"|`((?:[^`\\]|\\.)*)`/g;
  for (const match of withoutDeveloperCalls(withoutComments(source)).matchAll(pattern)) {
    const raw = match[1] ?? match[2] ?? match[3] ?? '';
    found.push(raw.replace(/\$\{[^}]*\}/g, ''));
  }
  return found;
}

/**
 * English on purpose, with the reason. Exact literals; keep this list short and justified.
 */
const ALLOWED_ENGLISH: ReadonlySet<string> = new Set([
  // Developer log lines the IDE controller hands to `say(...)` (the main log, read by support).
  'The  event could not be queued.',
  ' is back after  s.',
  'The leftover scan after the engine returned failed.',
  'The IDE was started again over the same workspace.',
  'Starting the IDE again failed.',
  'The machine is going to sleep: probes paused.',
  'The machine woke up: probes resume after the grace period.',
  'The IDE language could not be changed: ',
  // The same word in Spanish (the editor window status).
  'Error',
  // The display remediation the container entrypoint prints and the course web page matches:
  // English by contract (docs/run-command-contract.md). The app shows DISPLAY_REMEDIATION_ES() and
  // DISPLAY_REMEDIATION_NETWORK_ES().
  DISPLAY_REMEDIATION,
  DISPLAY_REMEDIATION_NETWORK,
  // `describeEngineForLog`: the engine line of the diagnostics zip and the logs, read by support.
  ' (tolerated, best effort: not part of the validated set)',
]);

/** English words a button, label or title is made of (single words never reach the 2-word rule). */
const ENGLISH_LABEL_WORDS = new Set(
  (
    'retry restart cancel close back copy copied continue next previous submit save open stop resume ' +
    'start finish done loading working error failed warning professor mode log out logout sign in ' +
    'delete remove update download upload install reinstall settings help details status session ' +
    'accept decline yes no ok publish clear exit quit'
  ).split(' '),
);

/** A short UI label: capitalised, one to three words, every word an English UI word ("Retry"). */
export function isEnglishLabel(text: string): boolean {
  const trimmed = text.trim();
  if (!/^[A-Z][a-z]+(?: [A-Za-z]+){0,2}$/.test(trimmed)) return false;
  return trimmed
    .toLowerCase()
    .split(' ')
    .every((word) => ENGLISH_LABEL_WORDS.has(word));
}

function englishLiterals(path: string): string[] {
  return literals(read(path)).filter(
    (text) => (looksEnglish(text) || isEnglishLabel(text)) && !ALLOWED_ENGLISH.has(text),
  );
}

// ---------------------------------------------------------------------------------------------
// 1. The student-facing sources
// ---------------------------------------------------------------------------------------------

/** Files of packages/core whose literals reach the screen (the rest are logs and ports). */
const CORE_STUDENT_FILES = [
  'container-checks.ts',
  'data-removal/executor.ts',
  'data-removal/inventory.ts',
  'data-removal/policy.ts',
  'egress-policy.ts',
  'engine-compat.ts',
  'pairing-flow.ts',
  'requirements.ts',
  'run-requirement-checks.ts',
  'runner-service.ts',
  'session-errors.ts',
  'setup/images-step.ts',
  'setup/orchestrator.ts',
  'setup/report-step.ts',
  'setup/repository-step.ts',
  'setup/view.ts',
  'submit.ts',
  'supervision/messages.ts',
  'tutor/tutor-errors.ts',
].map((file) => `packages/core/src/${file}`);

/** Files of the main process whose literals reach the screen or the student's console. */
const MAIN_STUDENT_FILES = [
  'adapters/backend-connectivity.ts',
  'adapters/local-data-store.ts',
  'adapters/safe-secure-storage.ts',
  'cleanup-command.ts',
  'ide-controller.ts',
  'repository-provider.ts',
  'session-controller.ts',
  'startup-guard.ts',
  'web-config.ts',
].map((file) => `apps/desktop/src/main/${file}`);

/** Renderer files of the student path: professor mode keeps English on purpose. */
const RENDERER_STUDENT_FILES = [
  'app-notices.ts',
  'cards.ts',
  'card-model.ts',
  'card-view.ts',
  'checks-view.ts',
  'composition-start.ts',
  'consent-loader.ts',
  'consent-summary.ts',
  'data-removal-screen.ts',
  'data-removal-view.ts',
  'demo-label.ts',
  'diagnostics-view.ts',
  'flow.ts',
  'i18n/es.ts',
  'ide-status.ts',
  'main.ts',
  'runner-log.ts',
  'session-status.ts',
  'setup-progress.ts',
  'setup-status.ts',
  'setup-view.ts',
  'submit-status.ts',
  'telemetry-status.ts',
].map((file) => `apps/desktop/src/renderer/${file}`);

describe('student-facing sources hold no English sentences', () => {
  it.each([...CORE_STUDENT_FILES, ...MAIN_STUDENT_FILES, ...RENDERER_STUDENT_FILES])(
    '%s',
    (path) => {
      expect(englishLiterals(path)).toEqual([]);
    },
  );

  it('the static HTML of the student screens is Spanish (professor and reviewer modes are English)', () => {
    const html = read('apps/desktop/src/renderer/index.html')
      // The professor and reviewer screens are out of scope and declare lang="en": both are
      // teacher-facing, like the rest of the desktop's technical copy.
      .replace(/<main id="screen-professor"[\s\S]*?<\/main>/, '')
      .replace(/<main id="screen-review"[\s\S]*?<\/main>/, '')
      .replace(/<!--[\s\S]*?-->/g, '');
    const text = html.replace(/<[^>]*>/g, ' ');
    expect(englishWords(text)).toEqual([]);
    // Short labels too: every piece of text between tags.
    const pieces = [...html.matchAll(/>([^<>]+)</g)].map((m) => (m[1] ?? '').trim());
    expect(pieces.filter(isEnglishLabel)).toEqual([]);
    expect(html).toMatch(/<html lang="es"[\s>]/);
  });
});

describe('the exported messages the student may read are Spanish', () => {
  // `app-container-hardening.ts` and `run-command.ts` are not scanned: their texts (the sandbox and
  // name-in-use messages, the builder validation errors, the docker flag documentation) are the
  // English contract with the course web page and the container entrypoint
  // (docs/run-command-contract.md), never translated.
  it.each([
    ['DISPLAY_REMEDIATION_ES()', DISPLAY_REMEDIATION_ES()],
    ['DISPLAY_REMEDIATION_NETWORK_ES()', DISPLAY_REMEDIATION_NETWORK_ES()],
    ['SUPPORTED_ENGINES_TEXT()', SUPPORTED_ENGINES_TEXT()],
    ['UNPUSHED_WORK_WARNING()', UNPUSHED_WORK_WARNING()],
    ['SESSION_ACTIVE_MESSAGE()', SESSION_ACTIVE_MESSAGE()],
    ['SERVICE_NOT_AVAILABLE_MESSAGE()', SERVICE_NOT_AVAILABLE_MESSAGE()],
    ...Object.entries(TUTOR_FAILURE_MESSAGES),
  ])('%s', (_name, text) => {
    expect(looksEnglish(text), text).toBe(false);
  });
});

describe('the dynamic texts the core builds are Spanish', () => {
  const lostReasons: SessionLostReason[] = [
    'revoked',
    'superseded',
    'revoked-by-admin',
    'expired',
    'token-invalid',
    'attempt-not-active',
  ];
  const failureClasses: Exclude<SetupFailureClass, 'DOCKER_PERMISSION'>[] = [
    'CHECK_CONNECTION',
    'RETRY_LATER',
    'START_DOCKER',
    'FREE_DISK',
    'SESSION_ENDED',
    'ATTEMPT_CLOSED',
    'CHALLENGE_CONFIG',
    'ENVIRONMENT_BROKEN',
    'WORKSPACE_CONFLICT',
    'WORKSPACE_PROVISIONING',
    'WORKSPACE_FAILED',
  ];

  it('lost-session, link-rejection and setup-failure sentences', () => {
    const texts = [
      ...lostReasons.map(describeLostReason),
      ...(
        [
          'invalid-code',
          'session-active',
          'busy',
          'pairing-pending',
          'blocked',
          'too-long',
        ] as const
      ).map(describeLinkRejection),
      ...failureClasses.map((failureClass) => describeSetupFailure(failureClass)),
      ...(['linux', 'windows', 'macos', undefined] as const).map((os) =>
        describeSetupFailure('DOCKER_PERMISSION', os),
      ),
      UNSUPPORTED_ENGINE_MESSAGE(),
    ];
    for (const text of texts) expect(looksEnglish(text), text).toBe(false);
  });

  it('pairing failures, whatever the server answers', () => {
    const problems = [undefined, 'pairing-code-invalid', 'consent-required', 'attempt-not-active']
      .concat([
        'environment-not-eligible',
        'session-not-active',
        'rate-limited',
        'validation-error',
      ])
      .flatMap((slug) =>
        [400, 429, 503, 500].map((status) => ({
          kind: 'problem' as const,
          status,
          ...(slug === undefined ? {} : { slug }),
        })),
      );
    const texts = [
      describePairingFailure({ kind: 'network', timedOut: true }).message,
      describePairingFailure({ kind: 'network', timedOut: false }).message,
      describePairingFailure({ kind: 'invalid-response' }).message,
      ...problems.map((problem) => describePairingFailure(problem).message),
    ];
    for (const text of texts) expect(looksEnglish(text), text).toBe(false);
  });

  it('supervision titles and details for every component and phase', () => {
    for (const component of [
      'engine',
      'ide',
      'editor',
      'editor-gateway',
      'ide-proxy',
      'toolchain-proxy',
    ] as const) {
      for (const phase of ['degraded', 'recovering', 'failed'] as const) {
        const { title, detail } = describeSupervision(component, phase);
        expect(looksEnglish(`${title} ${detail}`), `${component}/${phase}`).toBe(false);
      }
    }
  });

  it('the remediation of every failed requirement check', () => {
    const base = {
      totalRamBytes: 1,
      freeDiskBytes: 1,
      dockerRunning: false,
      wsl2: 'missing',
    } as const;
    const reports = [
      evaluateThresholds(base),
      evaluateThresholds({
        ...base,
        dockerRunning: true,
        dockerVersion: '20.10.7',
        wsl2: 'broken',
      }),
      evaluateThresholds({ ...base, dockerPermissionDenied: true, os: 'linux' }),
      evaluateThresholds({ ...base, dockerPermissionDenied: true, os: 'windows' }),
      evaluateThresholds({ ...base, dockerPermissionDenied: true, os: 'macos' }),
    ];
    const checks = reports.flat().filter((check) => check.status !== 'pass');
    expect(checks.length).toBeGreaterThan(5);
    for (const check of checks) {
      expect(looksEnglish(`${check.remediation ?? ''} ${check.detail ?? ''}`), check.id).toBe(
        false,
      );
    }
  });
});

// ---------------------------------------------------------------------------------------------
// 2. Every catalog key the renderer uses exists
// ---------------------------------------------------------------------------------------------

describe('the catalog keys the renderer uses', () => {
  const sources = RENDERER_STUDENT_FILES.filter((path) => !path.endsWith('i18n/es.ts')).map(
    (path) => [path, withoutComments(read(path))] as const,
  );
  const known = new Set<string>(Object.keys(es));
  const namespaces = new Set([...known].map((key) => key.split('.')[0]));

  /** Every identifier-shaped `a.b.c` literal whose first segment is a catalog namespace. */
  function keyLiterals(source: string): string[] {
    return [...source.matchAll(/'([a-zA-Z][a-zA-Z0-9-]*(?:\.[a-zA-Z0-9-]+)+)'/g)]
      .map((match) => match[1] ?? '')
      .filter((key) => namespaces.has(key.split('.')[0]));
  }

  it.each(sources)('%s uses only keys that exist', (_path, source) => {
    const missing = keyLiterals(source).filter((key) => !known.has(key));
    expect(missing).toEqual([]);
  });

  it('every t()/tn() call with a literal key points at a catalog entry', () => {
    for (const [, source] of sources) {
      for (const match of source.matchAll(/\btn?\(\s*'([^']+)'(?:\s*,\s*'([^']+)')?/g)) {
        for (const key of [match[1], match[2]]) {
          if (key !== undefined && /^[a-zA-Z]+\./.test(key)) expect(known.has(key), key).toBe(true);
        }
      }
    }
  });

  it('the keys built from a template exist for every id they can take', () => {
    const checkIds = {
      'app-build': true,
      'docker-access': true,
      'docker-running': true,
      'docker-version': true,
      'engine-os-type': true,
      'engine-memory': true,
      'engine-supported': true,
      wsl2: true,
      ram: true,
      disk: true,
      connectivity: true,
      display: true,
      'network-mode': true,
      'data-volume': true,
      'vm-accelerator': true,
      'vm-engine': true,
    } as const satisfies Record<RequirementCheckId, true>;
    for (const id of Object.keys(checkIds)) {
      for (const prefix of ['check', 'check.problem']) {
        expect(known.has(`${prefix}.${id}`), `${prefix}.${id}`).toBe(true);
      }
    }
    for (const status of ['pass', 'warn', 'fail', 'skipped', 'not-applicable']) {
      expect(known.has(`checks.status.${status}`), status).toBe(true);
    }
    for (const role of [
      'ide',
      'editor-gateway',
      'egress-proxy',
      'toolchain',
      'service',
      'repository-provisioner',
    ]) {
      expect(known.has(`prepare.purpose.${role}`), role).toBe(true);
    }
    for (const failureClass of [
      'CHECK_CONNECTION',
      'RETRY_LATER',
      'SESSION_ENDED',
      'ATTEMPT_CLOSED',
      'ENVIRONMENT_BROKEN',
      'WORKSPACE_CONFLICT',
      'FREE_DISK',
      'START_DOCKER',
      'DOCKER_PERMISSION',
      'CHALLENGE_CONFIG',
      'WORKSPACE_PROVISIONING',
      'WORKSPACE_FAILED',
    ]) {
      expect(known.has(`prepare.class.${failureClass}`), failureClass).toBe(true);
    }
  });

  it('the catalog itself holds no English sentence', () => {
    for (const [key, text] of Object.entries(es) as [MessageKey, string][]) {
      expect(looksEnglish(text), key).toBe(false);
    }
  });
});
