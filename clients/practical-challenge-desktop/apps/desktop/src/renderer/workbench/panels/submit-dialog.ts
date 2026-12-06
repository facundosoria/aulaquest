import { t } from '../../i18n';
import { submissionDisplay } from '../../submission-display';
import type { TestRunSummary } from './types';

export interface SubmitSummaryData {
  readonly filesCount: number;
  readonly dirty: boolean;
  readonly testSummary?: TestRunSummary | undefined;
  readonly attemptId?: string | undefined;
}

export type SubmitDialogState =
  | { readonly kind: 'idle' }
  | { readonly kind: 'confirming' }
  | { readonly kind: 'submitting' }
  | {
      readonly kind: 'done';
      readonly sha?: string | undefined;
      readonly submittedAt?: string | undefined;
      readonly alreadyFrozen?: boolean | undefined;
    }
  | { readonly kind: 'failed'; readonly message: string };

export interface SubmitDialogCallbacks {
  readonly onConfirm?: (() => Promise<unknown>) | (() => void) | undefined;
  readonly onCancel?: (() => void) | undefined;
  readonly onClose?: (() => void) | undefined;
  readonly onRetry?: (() => void) | undefined;
}

export function renderSubmitDialog(
  host: HTMLElement,
  state: SubmitDialogState,
  summary: SubmitSummaryData,
  callbacks: SubmitDialogCallbacks = {},
): void {
  host.replaceChildren();
  if (state.kind === 'idle') {
    host.hidden = true;
    return;
  }
  host.hidden = false;
  host.className = 'workbench-dialog-overlay';

  const modal = document.createElement('div');
  modal.className = 'workbench-dialog';
  modal.setAttribute('role', 'dialog');
  modal.setAttribute('aria-modal', 'true');

  switch (state.kind) {
    case 'confirming': {
      modal.setAttribute('aria-label', t('workbench.submit.confirmTitle'));

      const title = document.createElement('h2');
      title.className = 'workbench-dialog__title';
      title.textContent = t('workbench.submit.confirmTitle');

      const lead = document.createElement('p');
      lead.className = 'workbench-dialog__lead';
      lead.textContent = t('workbench.submit.confirmLead');

      const summaryCard = document.createElement('div');
      summaryCard.className = 'workbench-dialog__summary';

      const filesP = document.createElement('p');
      filesP.className = 'workbench-dialog__summary-item';
      filesP.textContent = t('workbench.submit.summaryFiles', { count: summary.filesCount });

      const dirtyP = document.createElement('p');
      dirtyP.className = `workbench-dialog__summary-item ${summary.dirty ? 'workbench-dialog__summary-item--warn' : ''}`;
      dirtyP.textContent = summary.dirty
        ? `⚠ ${t('workbench.submit.summaryDirty')}`
        : `✓ ${t('workbench.submit.summaryClean')}`;

      const testsP = document.createElement('p');
      testsP.className = 'workbench-dialog__summary-item';
      if (summary.testSummary && summary.testSummary.total > 0) {
        const testsText = t('workbench.tests.summary', {
          passed: summary.testSummary.passed,
          failed: summary.testSummary.failed,
          skipped: summary.testSummary.skipped,
        });
        testsP.textContent = t('workbench.submit.summaryTests', { summary: testsText });
      } else {
        testsP.textContent = t('workbench.submit.summaryTestsNone');
      }

      const warningP = document.createElement('p');
      warningP.className = 'workbench-dialog__warning';
      warningP.textContent = t('workbench.submit.unpushedWarning');

      summaryCard.append(filesP, dirtyP, testsP, warningP);

      const actions = document.createElement('div');
      actions.className = 'workbench-dialog__actions';

      const cancelBtn = document.createElement('button');
      cancelBtn.type = 'button';
      cancelBtn.className = 'workbench-btn workbench-btn--secondary';
      cancelBtn.textContent = t('workbench.submit.cancelAction');
      cancelBtn.addEventListener('click', () => {
        callbacks.onCancel?.();
      });

      const confirmBtn = document.createElement('button');
      confirmBtn.type = 'button';
      confirmBtn.className = 'workbench-btn workbench-btn--primary';
      confirmBtn.textContent = t('workbench.submit.confirmAction');
      confirmBtn.addEventListener('click', () => {
        void callbacks.onConfirm?.();
      });

      actions.append(cancelBtn, confirmBtn);
      modal.append(title, lead, summaryCard, actions);
      break;
    }

    case 'submitting': {
      modal.setAttribute('aria-label', t('workbench.submit.submittingTitle'));

      const spinner = document.createElement('div');
      spinner.className = 'panel-view__spinner panel-view__spinner--large';
      spinner.setAttribute('aria-hidden', 'true');

      const title = document.createElement('h2');
      title.className = 'workbench-dialog__title';
      title.textContent = t('workbench.submit.submittingTitle');

      const detail = document.createElement('p');
      detail.className = 'workbench-dialog__lead';
      detail.textContent = t('workbench.submit.submittingDetail');

      modal.append(spinner, title, detail);
      break;
    }

    case 'done': {
      const isAlready = state.alreadyFrozen === true;
      const titleText = isAlready
        ? t('workbench.submit.alreadySubmittedTitle')
        : t('workbench.submit.successTitle');
      modal.setAttribute('aria-label', titleText);

      const title = document.createElement('h2');
      title.className = 'workbench-dialog__title workbench-dialog__title--success';
      title.textContent = titleText;

      // One paragraph per line: when it was received, its short receipt and the read-only notice.
      const display = submissionDisplay(state.submittedAt ?? new Date().toISOString(), state.sha);
      const lines = isAlready
        ? [t('workbench.submit.alreadySubmittedDetail')]
        : [display.received, display.receipt, t('workbench.submit.readOnlyDetail')];
      const details = lines
        .filter((line): line is string => line !== undefined)
        .map((line) => {
          const paragraph = document.createElement('p');
          paragraph.className = 'workbench-dialog__lead';
          paragraph.textContent = line;
          return paragraph;
        });

      const actions = document.createElement('div');
      actions.className = 'workbench-dialog__actions';

      const closeBtn = document.createElement('button');
      closeBtn.type = 'button';
      closeBtn.className = 'workbench-btn workbench-btn--primary';
      closeBtn.textContent = t('workbench.submit.closeAction');
      closeBtn.addEventListener('click', () => {
        callbacks.onClose?.();
      });

      actions.append(closeBtn);
      modal.append(title, ...details, actions);
      break;
    }

    case 'failed': {
      modal.setAttribute('aria-label', t('workbench.submit.failureTitle'));

      const title = document.createElement('h2');
      title.className = 'workbench-dialog__title workbench-dialog__title--error';
      title.textContent = t('workbench.submit.failureTitle');

      const detail = document.createElement('p');
      detail.className = 'workbench-dialog__lead';
      detail.textContent = state.message;

      const actions = document.createElement('div');
      actions.className = 'workbench-dialog__actions';

      const cancelBtn = document.createElement('button');
      cancelBtn.type = 'button';
      cancelBtn.className = 'workbench-btn workbench-btn--secondary';
      cancelBtn.textContent = t('workbench.submit.cancelAction');
      cancelBtn.addEventListener('click', () => {
        callbacks.onCancel?.();
      });

      const retryBtn = document.createElement('button');
      retryBtn.type = 'button';
      retryBtn.className = 'workbench-btn workbench-btn--primary';
      retryBtn.textContent = t('workbench.submit.retryAction');
      retryBtn.addEventListener('click', () => {
        callbacks.onRetry?.();
      });

      actions.append(cancelBtn, retryBtn);
      modal.append(title, detail, actions);
      break;
    }
  }

  host.append(modal);
}
