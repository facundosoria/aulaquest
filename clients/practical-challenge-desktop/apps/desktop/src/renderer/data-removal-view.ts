import type {
  DataRemovalInventoryView,
  DataRemovalRequest,
  DataRemovalResultView,
} from '../shared/ipc';
import { t, tn, type MessageKey } from './i18n';

export const sessionActiveNotice = (): string => t('removal.sessionActive');

/**
 * Mirrors the rule the main process enforces (it validates again): the student types the suffix the main
 * process sent, which is the last 4 characters of the key, or the whole key when it is shorter.
 */
export function confirmationMatches(keySuffix: string, typed: string): boolean {
  return keySuffix !== '' && typed.trim() === keySuffix;
}

export interface WorkspaceChoice {
  readonly name: string;
  readonly checked: boolean;
  readonly typed: string;
}

/** Workspaces are unchecked by default: only the ones ticked are sent, with what was typed. */
export function buildRemovalRequest(choices: readonly WorkspaceChoice[]): DataRemovalRequest {
  return {
    workspaceVolumes: choices
      .filter((choice) => choice.checked)
      .map((choice) => ({ name: choice.name, confirmation: choice.typed })),
  };
}

/** What "Remove app data" will do, in plain sentences. */
export function describeInventorySummary(view: DataRemovalInventoryView): string[] {
  const lines: string[] = [];
  lines.push(
    view.appData.length === 0
      ? t('removal.summary.noFiles')
      : t('removal.summary.files', { list: view.appData.join(', ') }),
  );
  if (view.pendingEvidence > 0) {
    lines.push(
      tn('removal.summary.evidence.one', 'removal.summary.evidence.many', view.pendingEvidence),
    );
  }
  if (view.dockerAvailable) {
    lines.push(
      t('removal.summary.docker', {
        containers: tn(
          'removal.unit.container.one',
          'removal.unit.container.many',
          view.containers,
        ),
        networks: tn('removal.unit.network.one', 'removal.unit.network.many', view.networks),
        volumes: tn('removal.unit.volume.one', 'removal.unit.volume.many', view.scratchVolumes),
      }),
    );
  } else {
    lines.push(t('removal.summary.dockerDown'));
  }
  if (view.images.length > 0) {
    lines.push(
      tn(
        'removal.summary.images.one',
        'removal.summary.images.many',
        view.images.filter((image) => image.present).length,
      ),
    );
  }
  lines.push(...view.notes);
  return lines;
}

// Keys, worded when the result is described: the text follows a change of language.
const REASONS: Readonly<Record<string, MessageKey>> = {
  'confirmation-mismatch': 'removal.reason.mismatch',
  'not-in-inventory': 'removal.reason.notFound',
};

/** The outcome, including every item that could not be removed. */
export function describeRemovalResult(result: DataRemovalResultView): string[] {
  if (result.kind === 'refused') return [result.message];
  const lines = [tn('removal.result.removed.one', 'removal.result.removed.many', result.removed)];
  for (const failure of result.failures) {
    lines.push(t('removal.result.failure', { name: failure.name, message: failure.message }));
  }
  for (const entry of result.rejected) {
    lines.push(`${entry.name}: ${t(REASONS[entry.reason] ?? 'removal.reason.kept')}`);
  }
  if (result.keptWorkspaces.length > 0) {
    lines.push(
      tn('removal.result.kept.one', 'removal.result.kept.many', result.keptWorkspaces.length),
    );
  }
  return lines;
}

/**
 * Class names of one workspace row of the "Remove app data" screen. The checkbox and the text field
 * used to be bare `<input>`s under the global `input { width: 100% }`, which stretched the checkbox
 * over the whole row; the rows are laid out by these classes instead (see `styles.css`).
 */
export const WORKSPACE_ROW_CLASSES = {
  item: 'workspace-row',
  check: 'workspace-row__check',
  confirm: 'workspace-row__confirm',
} as const;
