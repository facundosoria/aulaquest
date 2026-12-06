// The "Preparar mi equipo" screen as plain data: given a `TutorialView`, what the screen shows (title,
// lead, the banner if any, the blocks and the buttons). No DOM here, so every state is unit tested.
// The texts are read with `t` on each call, so the screen words them again after a language change.
import type { ImageRole } from '@tpi/core';
import type {
  ToolchainFamily,
  TutorialOutcomeSummary,
  TutorialPreparingStep,
  TutorialUnavailableReason,
  TutorialView,
} from '../shared/tutorial';
import { decimalMark, t, type MessageKey } from './i18n';

export type TutorialActionId =
  'accept' | 'cancel' | 'leave' | 'retry' | 'retry-cleanup' | 'quit' | 'finish-editor';

export interface TutorialAction {
  readonly id: TutorialActionId;
  readonly label: string;
  readonly primary: boolean;
  readonly disabled: boolean;
}

export interface TutorialBanner {
  readonly tone: 'info' | 'warn';
  /** `note` for the practice banner, `status` for a notice, `alert` for why the tutorial is closed. */
  readonly role: 'note' | 'status' | 'alert';
  readonly text: string;
}

export type TutorialBlock =
  | { readonly kind: 'text'; readonly text: string }
  | {
      readonly kind: 'list';
      readonly title?: string;
      readonly items: readonly string[];
      readonly ordered?: boolean;
    }
  | {
      readonly kind: 'progress';
      readonly label: string;
      readonly valueText: string;
      readonly percent: number;
      readonly done: number;
      readonly total: number;
    }
  /** The optional toolchains checkbox of the review screen. */
  | { readonly kind: 'check'; readonly checked: boolean; readonly label: string }
  /** A read-only checklist: what the student has done, ticked by the app, not by the student. */
  | {
      readonly kind: 'checklist';
      readonly items: readonly { readonly label: string; readonly done: boolean }[];
    };

export interface TutorialScreenModel {
  readonly kind: TutorialView['kind'];
  readonly title: string;
  readonly lead: string;
  /** Only the state that needs one carries a banner; the others have `undefined`. */
  readonly banner: TutorialBanner | undefined;
  readonly blocks: readonly TutorialBlock[];
  readonly actions: readonly TutorialAction[];
  /** The screen is working: the body is marked busy for assistive technology. */
  readonly busy: boolean;
}

const ROLE_KEYS: Readonly<Record<ImageRole, MessageKey>> = {
  toolchain: 'tutorial.role.toolchain',
  service: 'tutorial.role.service',
  ide: 'tutorial.role.ide',
  'editor-gateway': 'tutorial.role.editor-gateway',
  'egress-proxy': 'tutorial.role.egress-proxy',
  'sql-runner': 'tutorial.role.sql-runner',
  'repository-provisioner': 'tutorial.role.repository-provisioner',
};

/** Product names of the toolchains: the same in every language, so they are not catalog keys. */
const FAMILY_NAMES: Readonly<Record<ToolchainFamily, string>> = {
  java: 'Java',
  node: 'Node',
  csharp: 'C#',
};

/** What a toolchain image is called in the review: the family, not the generic role. */
const FAMILY_ROLE_KEYS: Readonly<Record<ToolchainFamily, MessageKey>> = {
  java: 'tutorial.role.toolchain.java',
  node: 'tutorial.role.toolchain.node',
  csharp: 'tutorial.role.toolchain.csharp',
};

const UNAVAILABLE_KEYS: Readonly<Record<TutorialUnavailableReason, MessageKey>> = {
  session: 'tutorial.unavailable.session',
  restoring: 'tutorial.unavailable.restoring',
  docker: 'tutorial.unavailable.docker',
};

const PREPARING_KEYS: Readonly<Record<TutorialPreparingStep, MessageKey>> = {
  workspace: 'tutorial.preparing.workspace',
  sample: 'tutorial.preparing.sample',
  dependencies: 'tutorial.preparing.dependencies',
  editor: 'tutorial.preparing.editor',
};

/** The reasons the main process gives for a failure. Anything else reads as the generic message. */
const FAILURE_KEYS: ReadonlyMap<string, MessageKey> = new Map<string, MessageKey>([
  ['network', 'tutorial.failed.network'],
  ['pull-timeout', 'tutorial.failed.pull-timeout'],
  ['registry-unavailable', 'tutorial.failed.registry-unavailable'],
  ['disk-full', 'tutorial.failed.disk-full'],
  ['daemon-unavailable', 'tutorial.failed.daemon-unavailable'],
  ['docker-permission', 'tutorial.failed.docker-permission'],
  ['image-not-found', 'tutorial.failed.image-not-found'],
  ['digest-mismatch', 'tutorial.failed.digest-mismatch'],
  ['lock-unusable', 'tutorial.failed.lock-unusable'],
  ['java-not-configured', 'tutorial.failed.java-not-configured'],
  ['catalog-unavailable', 'tutorial.failed.catalog-unavailable'],
  ['ide-prepare-failed', 'tutorial.failed.ide-prepare-failed'],
  ['ide-launch-failed', 'tutorial.failed.ide-launch-failed'],
  ['workspace-conflict', 'tutorial.failed.workspace-conflict'],
  ['internal', 'tutorial.failed.internal'],
]);

const BYTES_PER_GB = 1024 ** 3;

/**
 * `1,1 GB`: gigabytes with one decimal, in the decimal mark of the current language. Rounded up to the
 * tenth, so the estimate on screen is never smaller than what the disk will take.
 */
export function formatGigabytes(bytes: number): string {
  const safe = Number.isFinite(bytes) && bytes > 0 ? bytes : 0;
  // The toFixed(6) keeps floating point noise (1.0000000001 GB) from adding a tenth.
  const tenths = Math.ceil(Number(((safe / BYTES_PER_GB) * 10).toFixed(6)));
  return `${(tenths / 10).toFixed(1).replace('.', decimalMark())} GB`;
}

/** `Java, Node`: the names of the toolchain families, in the order given. */
export function familyNames(families: readonly ToolchainFamily[]): string {
  return families.map((family) => FAMILY_NAMES[family]).join(', ');
}

const text = (value: string): TutorialBlock => ({ kind: 'text', text: value });

const action = (
  id: TutorialActionId,
  label: string,
  extra: { readonly primary?: boolean; readonly disabled?: boolean } = {},
): TutorialAction => ({
  id,
  label,
  primary: extra.primary ?? false,
  disabled: extra.disabled ?? false,
});

/**
 * The three things a finished run can claim, told apart: the images that came down, the sample's
 * tests that really passed, and what was not available.
 */
function finishedBlocks(summary: TutorialOutcomeSummary): readonly TutorialBlock[] {
  const tests = !summary.javaAvailable
    ? t('tutorial.finished.tests.noJava')
    : summary.testsVerified
      ? t('tutorial.finished.tests.verified')
      : t('tutorial.finished.tests.notVerified');
  const omitted =
    summary.omitted.length === 0
      ? []
      : [text(t('tutorial.finished.omitted', { families: familyNames(summary.omitted) }))];
  return [
    {
      kind: 'list',
      title: t('tutorial.finished.imagesTitle'),
      items: [t('tutorial.finished.platform'), ...summary.families.map((f) => FAMILY_NAMES[f])],
    },
    text(tests),
    ...omitted,
  ];
}

/** What the tutorial screen shows for `view`. */
export function tutorialScreenModel(view: TutorialView): TutorialScreenModel {
  const title = t('tutorial.title');
  const lead = t('tutorial.lead');
  const base = {
    kind: view.kind,
    banner: undefined,
    blocks: [] as readonly TutorialBlock[],
    actions: [] as readonly TutorialAction[],
    busy: false,
  };

  switch (view.kind) {
    case 'idle':
      return {
        ...base,
        title,
        lead: t('tutorial.loading'),
        busy: true,
        actions: [action('leave', t('tutorial.back'), { primary: true })],
      };

    case 'unavailable':
      return {
        ...base,
        title,
        lead,
        banner: { tone: 'warn', role: 'alert', text: t(UNAVAILABLE_KEYS[view.reason]) },
        actions: [action('leave', t('tutorial.back'), { primary: true })],
      };

    case 'review': {
      const { plan } = view;
      const omitted =
        plan.omitted.length === 0
          ? []
          : [text(t('tutorial.review.omitted', { families: familyNames(plan.omitted) }))];
      return {
        ...base,
        title,
        lead,
        banner: plan.javaAvailable
          ? undefined
          : { tone: 'warn', role: 'status', text: t('tutorial.review.noJava') },
        blocks: [
          {
            kind: 'list',
            title: t('tutorial.review.imagesTitle'),
            items: plan.images.map(
              (image) =>
                `${t(image.family === undefined ? ROLE_KEYS[image.role] : FAMILY_ROLE_KEYS[image.family])}: ${formatGigabytes(image.sizeBytes)}`,
            ),
          },
          text(t('tutorial.review.total', { size: formatGigabytes(plan.totalBytes) })),
          text(t('tutorial.review.docker')),
          text(t('tutorial.review.cleanup')),
          text(t('tutorial.review.noRecords')),
          text(t('tutorial.review.noTelemetry')),
          { kind: 'check', checked: plan.includeNodeAndCsharp, label: t('tutorial.review.extra') },
          ...omitted,
        ],
        actions: [
          action('accept', t('tutorial.review.accept'), { primary: true }),
          action('leave', t('tutorial.cancel')),
        ],
      };
    }

    case 'downloading': {
      const percent =
        view.total > 0 ? Math.min(100, Math.round((view.done / view.total) * 100)) : 0;
      const alreadyThere = view.current === undefined && view.total > 0 && view.done >= view.total;
      const label =
        view.current !== undefined
          ? t('tutorial.downloading.current', { role: t(ROLE_KEYS[view.current]) })
          : alreadyThere
            ? t('tutorial.downloading.present')
            : t('tutorial.downloading.starting');
      // While one image comes down, say which one it is ("image 2 of 4"), not how many are finished.
      const shown = view.current === undefined ? view.done : Math.min(view.done + 1, view.total);
      return {
        ...base,
        title: t('tutorial.downloading.title'),
        lead: t('tutorial.downloading.lead'),
        blocks: [
          {
            kind: 'progress',
            label,
            valueText: t('tutorial.downloading.count', { done: shown, total: view.total }),
            percent,
            done: view.done,
            total: view.total,
          },
          ...(view.cancelling ? [text(t('tutorial.downloading.cancelling'))] : []),
        ],
        actions: [action('cancel', t('tutorial.cancel'), { disabled: view.cancelling })],
        busy: true,
      };
    }

    case 'preparing':
      return {
        ...base,
        title: t('tutorial.preparing.title'),
        lead: t('tutorial.preparing.lead'),
        blocks: [text(t(PREPARING_KEYS[view.step]))],
        busy: true,
      };

    case 'editor':
      return {
        ...base,
        title: t('tutorial.editor.title'),
        lead: t('tutorial.editor.lead'),
        banner: { tone: 'info', role: 'note', text: t('tutorial.editor.banner') },
        blocks: [
          {
            kind: 'list',
            ordered: true,
            items: [
              t('tutorial.editor.step1'),
              t('tutorial.editor.step2'),
              t('tutorial.editor.step3'),
            ],
          },
          {
            kind: 'checklist',
            items: [{ label: t('tutorial.editor.check.tests'), done: view.testsPassed }],
          },
        ],
        actions: [action('finish-editor', t('tutorial.editor.finish'), { primary: true })],
      };

    case 'cleaning':
      return {
        ...base,
        title: t('tutorial.cleaning.title'),
        lead: t('tutorial.cleaning.lead'),
        busy: true,
      };

    case 'finished': {
      const verified = view.testsVerified;
      return {
        ...base,
        title: verified ? t('tutorial.finished.title') : t('tutorial.finished.titleImages'),
        lead: verified ? t('tutorial.finished.lead') : t('tutorial.finished.leadImages'),
        blocks: finishedBlocks(view),
        actions: [
          action('leave', t('tutorial.back'), { primary: true }),
          action('quit', t('tutorial.quit')),
        ],
      };
    }

    case 'cleanup-pending':
      return {
        ...base,
        title: t('tutorial.cleanupPending.title'),
        lead: t('tutorial.cleanupPending.lead'),
        banner: { tone: 'warn', role: 'alert', text: t('tutorial.cleanupPending.banner') },
        blocks: view.summary === undefined ? [] : finishedBlocks(view.summary),
        actions: [
          action('retry-cleanup', t('tutorial.cleanupPending.retry'), { primary: true }),
          action('leave', t('tutorial.back')),
        ],
      };

    case 'failed': {
      const reasonKey = FAILURE_KEYS.get(view.reason) ?? 'tutorial.failed.generic';
      return {
        ...base,
        title: t('tutorial.failed.title'),
        lead,
        blocks: [text(t(reasonKey))],
        actions: [
          ...(view.retry ? [action('retry', t('tutorial.retry'), { primary: true })] : []),
          action('leave', t('tutorial.back'), { primary: !view.retry }),
        ],
      };
    }
  }
}

/**
 * Asks the main process to leave the tutorial and reads the state it has afterwards. The student goes
 * back only when that state is idle: a cleanup that could not close the tutorial IDE keeps its retry
 * screen, and the screen shows it instead of walking away. `isCurrent` drops a late answer.
 */
export async function leaveTutorial(
  api: { leave(): Promise<void>; state(): Promise<TutorialView> },
  handlers: { isCurrent(): boolean; show(view: TutorialView): void; back(): void },
): Promise<void> {
  try {
    await api.leave();
  } catch {
    // The state below says what really happened.
  }
  let view: TutorialView;
  try {
    view = await api.state();
  } catch {
    return;
  }
  if (!handlers.isCurrent()) return;
  handlers.show(view);
  if (view.kind === 'idle') handlers.back();
}
