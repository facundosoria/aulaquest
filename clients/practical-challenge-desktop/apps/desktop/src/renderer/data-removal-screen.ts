// "Remove app data" screen (DSK-009). The renderer shows the dry-run inventory the main process
// returns and sends back only the ticked workspaces with what the student typed; the main process
// validates that again and refuses while a session is active.
import type { DataRemovalInventoryView, DataRemovalResultView } from '../shared/ipc';
import {
  buildRemovalRequest,
  confirmationMatches,
  describeInventorySummary,
  describeRemovalResult,
  WORKSPACE_ROW_CLASSES,
  type WorkspaceChoice,
} from './data-removal-view';
import { required, requiredButton } from './dom';
import { t } from './i18n';

export interface DataRemovalScreenHooks {
  readonly show: () => void;
  readonly leave: () => void;
}

export interface DataRemovalScreen {
  /**
   * The language changed: words the open screen again (the inventory is asked for again, since the
   * main process words its notes) without losing the ticked workspaces or what the student typed.
   */
  readonly relabel: () => Promise<void>;
}

function fillList(list: HTMLElement, lines: readonly string[]): void {
  list.replaceChildren(
    ...lines.map((line) => {
      const item = document.createElement('li');
      item.textContent = line;
      return item;
    }),
  );
}

export function initDataRemovalScreen(hooks: DataRemovalScreenHooks): DataRemovalScreen {
  const refused = required('data-removal-refused');
  const summary = required('data-removal-summary');
  const workspacesSection = required('data-removal-workspaces');
  const warning = required('data-removal-warning');
  const workspaceList = required('data-removal-workspace-list');
  const result = required('data-removal-result');
  const run = requiredButton('data-removal-run');
  const back = requiredButton('data-removal-back');
  const finish = requiredButton('data-removal-finish');
  const choices = new Map<string, WorkspaceChoice>();
  /** The confirmation field of each workspace row, to word it again in place. */
  const confirmFields = new Map<string, HTMLInputElement>();
  let current: DataRemovalInventoryView | undefined;
  let open = false;
  /** Counts openings and closings, so a late answer for an earlier visit is dropped. */
  let visits = 0;
  /** The last removal on screen, kept so a change of language can describe it again. */
  let outcome: DataRemovalResultView | 'failed' | undefined;

  const refreshRun = (): void => {
    const ticked = [...choices.values()].filter((choice) => choice.checked);
    const keys = new Map((current?.workspaces ?? []).map((w) => [w.name, w.keySuffix]));
    const confirmed = ticked.every((choice) =>
      confirmationMatches(keys.get(choice.name) ?? '', choice.typed),
    );
    run.disabled = current === undefined || current.sessionActive || !confirmed;
  };

  const labelConfirm = (typed: HTMLInputElement, name: string): void => {
    typed.placeholder = t('removal.confirm.placeholder');
    typed.setAttribute('aria-label', t('removal.confirm.label', { name }));
  };

  const showInventory = (view: DataRemovalInventoryView): void => {
    refused.hidden = !view.sessionActive;
    refused.textContent = view.sessionActive ? t('removal.sessionActive') : '';
    fillList(summary, describeInventorySummary(view));
    warning.textContent = view.warning ?? '';
  };

  const showResult = (): void => {
    if (outcome === undefined) return;
    fillList(result, outcome === 'failed' ? [t('removal.failed')] : describeRemovalResult(outcome));
  };

  const renderWorkspaces = (view: DataRemovalInventoryView): void => {
    choices.clear();
    confirmFields.clear();
    workspacesSection.hidden = view.workspaces.length === 0;
    workspaceList.replaceChildren(
      ...view.workspaces.map((workspace) => {
        choices.set(workspace.name, { name: workspace.name, checked: false, typed: '' });
        const item = document.createElement('li');
        item.className = WORKSPACE_ROW_CLASSES.item;
        const label = document.createElement('label');
        label.className = WORKSPACE_ROW_CLASSES.check;
        const box = document.createElement('input');
        box.type = 'checkbox';
        const typed = document.createElement('input');
        typed.type = 'text';
        typed.className = WORKSPACE_ROW_CLASSES.confirm;
        typed.maxLength = 32;
        typed.disabled = true;
        typed.autocomplete = 'off';
        labelConfirm(typed, workspace.name);
        confirmFields.set(workspace.name, typed);
        const update = (): void => {
          choices.set(workspace.name, {
            name: workspace.name,
            checked: box.checked,
            typed: typed.value,
          });
          typed.disabled = !box.checked;
          refreshRun();
        };
        box.addEventListener('change', update);
        typed.addEventListener('input', update);
        label.append(box, ` ${workspace.name}`);
        item.append(label, ' ', typed);
        return item;
      }),
    );
  };

  const load = async (): Promise<void> => {
    result.hidden = true;
    finish.hidden = true;
    outcome = undefined;
    const view = await window.tpi.dataRemoval.inventory();
    current = view;
    showInventory(view);
    renderWorkspaces(view);
    refreshRun();
  };

  required('data-removal-open').addEventListener('click', () => {
    open = true;
    visits += 1;
    hooks.show();
    void load();
  });
  back.addEventListener('click', () => {
    open = false;
    visits += 1;
    hooks.leave();
  });
  finish.addEventListener('click', () => {
    void window.tpi.dataRemoval.finish();
  });
  run.addEventListener('click', () => {
    run.disabled = true;
    void window.tpi.dataRemoval
      .run(buildRemovalRequest([...choices.values()]))
      .then((done) => {
        outcome = done;
        showResult();
        result.hidden = false;
        finish.hidden = done.kind !== 'done';
      })
      .catch(() => {
        outcome = 'failed';
        showResult();
        result.hidden = false;
      });
  });

  return {
    relabel: async () => {
      const previous = current;
      if (!open || previous === undefined) return;
      const visit = visits;
      showResult();
      for (const [name, typed] of confirmFields) labelConfirm(typed, name);
      let view: DataRemovalInventoryView;
      try {
        view = await window.tpi.dataRemoval.inventory();
      } catch {
        return; // What is on screen stays; the next opening asks again.
      }
      // The screen was closed or loaded again meanwhile: that load words it.
      if (visits !== visit || current !== previous) return;
      current = view;
      showInventory(view);
      // The same workspaces keep their rows (ticks and typed text); a different list is drawn anew.
      const same =
        view.workspaces.length === confirmFields.size &&
        view.workspaces.every((workspace) => confirmFields.has(workspace.name));
      if (!same) renderWorkspaces(view);
      refreshRun();
    },
  };
}
