// Reviewer mode screen: the attempt and its commit, the components, the log
// panel, the preview and the stop control. Everything privileged goes through `window.tpi.review`;
// what is shown for each state is decided by the pure functions of `review-view.ts`.
import type { ReviewLogsView, ReviewView } from '../shared/ipc';
import type { ReviewSessionStatus } from '../shared/review-authoring';
import { required, requiredButton } from './dom';
import { t } from './i18n';
import { describeLogs, describeReview, type ReviewScreenView } from './review-view';

export interface ReviewScreenHooks {
  /** Reviewer mode is showing (or failed): the screen has to be visible. */
  readonly show: () => void;
  /** Reviewer mode was left: back to the screen the reviewer came from. */
  readonly leave: () => void;
}

export interface ReviewScreenHandle {
  /** Shows the screen without a state change (the drawer's "Review a submission"). */
  open(): void;
  /** Redraws the worded parts after a language change. */
  relabel(): void;
}

export function initReviewScreen(hooks: ReviewScreenHooks): ReviewScreenHandle {
  const stop = requiredButton('review-stop');
  const openPreview = requiredButton('review-open-preview');
  const openCode = requiredButton('review-open-code');
  const panel = required('review-panel');
  const title = required('review-title');
  const detail = required('review-detail');
  const items = required('review-items');
  const commit = required('review-commit');
  const components = required('review-components');
  const logs = required('review-logs');
  const busy = required('review-busy');
  const sessionBar = required('review-session');
  const sessionRemaining = required('review-session-remaining');
  const sessionExtend = requiredButton('review-session-extend');
  const sessionCap = required('review-session-cap');
  const webToast = required('review-toast');

  function labelStatic(): void {
    required('review-heading').textContent = t('review.heading');
    required('review-lead').textContent = t('review.lead');
    required('review-submission-title').textContent = t('review.submission');
    required('review-logs-title').textContent = t('review.technicalLog');
    openCode.textContent = t('review.viewCode');
    openPreview.textContent = t('review.openPreview');
    stop.textContent = t('review.stop');
  }

  let current: ReviewView = { kind: 'idle' };
  let sessionStatus: ReviewSessionStatus | null = null;
  let sessionWarnedFor: string | null = null;
  let toastTimer: ReturnType<typeof setTimeout> | undefined;
  let loadingLogs = false;
  /** The reviewer closed the screen: a state change does not reopen it until a new review starts. */
  let dismissed = false;

  title.tabIndex = -1;

  function open(): void {
    dismissed = false;
    hooks.show();
    title.focus();
  }

  function showToast(message: string): void {
    if (toastTimer !== undefined) clearTimeout(toastTimer);
    webToast.textContent = message;
    webToast.hidden = false;
    toastTimer = setTimeout(() => {
      webToast.hidden = true;
      toastTimer = undefined;
    }, 3_000);
  }

  function remainingLabel(milliseconds: number): string {
    const totalSeconds = Math.max(0, Math.ceil(milliseconds / 1_000));
    const hours = Math.floor(totalSeconds / 3_600);
    const minutes = Math.floor((totalSeconds % 3_600) / 60);
    const seconds = totalSeconds % 60;
    if (hours > 0) return `${String(hours)} h ${String(minutes)} min`;
    if (minutes > 0) return `${String(minutes)} min ${String(seconds)} s`;
    return `${String(seconds)} s`;
  }

  function renderSession(): void {
    const status = sessionStatus;
    if (status === null || !status.active || status.expiresAt === null) {
      sessionBar.hidden = true;
      return;
    }
    const expires = Date.parse(status.expiresAt);
    const extendable = status.extendableAt === null ? NaN : Date.parse(status.extendableAt);
    if (Number.isNaN(expires)) {
      sessionBar.hidden = true;
      return;
    }
    const now = Date.now();
    const remaining = Math.max(0, expires - now);
    const inWindow = !Number.isNaN(extendable) && now >= extendable;
    sessionBar.hidden = false;
    sessionBar.classList.toggle('is-warning', inWindow);
    sessionRemaining.textContent = t('review.sessionExpires', {
      time: remainingLabel(remaining),
    });
    sessionExtend.hidden = !(inWindow && status.canExtend);
    sessionCap.textContent = t('review.sessionMax');
    const maxReached =
      inWindow && !status.canExtend && status.maxExpiresAt !== null && remaining > 0;
    sessionCap.hidden = !maxReached;
    if (inWindow && status.expiresAt !== sessionWarnedFor) {
      sessionWarnedFor = status.expiresAt;
      showToast(t('review.sessionWarning'));
    } else if (!inWindow) {
      sessionWarnedFor = null;
    }
  }

  function applySession(status: ReviewSessionStatus): void {
    sessionStatus = status;
    renderSession();
  }

  async function extendReview(): Promise<void> {
    if (sessionStatus === null || !sessionStatus.canExtend) return;
    sessionExtend.disabled = true;
    try {
      applySession(await window.tpi.review.extendSession());
      showToast(t('review.sessionExtended'));
    } catch {
      showToast(t('review.sessionExtendFailed'));
    } finally {
      sessionExtend.disabled = false;
      renderSession();
    }
  }

  function renderLogs(logsView: ReviewLogsView): void {
    const lines = describeLogs(logsView);
    logs.textContent = lines.join('\n');
  }

  function refreshLogs(): void {
    if (loadingLogs) return;
    loadingLogs = true;
    window.tpi.review
      .logs()
      .then(renderLogs, () => undefined)
      .finally(() => {
        loadingLogs = false;
      });
  }

  function renderComponents(view: ReviewScreenView): void {
    components.replaceChildren(
      ...view.components.map((component) => {
        const item = document.createElement('li');
        item.textContent = `${component.alias}: ${component.outcome}${
          component.reason === undefined ? '' : ` — ${component.reason}`
        }`;
        return item;
      }),
    );
  }

  function render(view: ReviewView): void {
    current = view;
    const described = describeReview(view);
    panel.className = `ide-panel ide-panel--${described.tone}`;
    title.textContent = described.title;
    detail.textContent = described.detail;
    items.replaceChildren(
      ...described.items.map((item) => {
        const li = document.createElement('li');
        li.textContent = item;
        return li;
      }),
    );
    items.hidden = described.items.length === 0;
    busy.hidden = described.tone !== 'busy';
    stop.disabled = !described.canStop;
    openPreview.disabled = !described.canPreview;
    openCode.disabled = !described.canInspect;
    renderComponents(described);

    const showing = view.kind === 'ready' || view.kind === 'starting' || view.kind === 'preparing';
    commit.hidden = !showing;
    if (view.kind === 'ready') {
      commit.textContent = `Commit ${view.submittedSha.slice(0, 7)}`;
    } else if (view.kind === 'starting' || view.kind === 'preparing') {
      commit.textContent = `Commit ${view.submittedSha.slice(0, 7)}`;
    }
    refreshLogs();

    if (view.kind === 'idle') return;
    if (view.kind === 'stopped') {
      // Nothing to review any more: the reviewer goes back to where they were.
      dismissed = false;
      hooks.leave();
      return;
    }
    if (!dismissed) hooks.show();
  }

  stop.addEventListener('click', () => {
    if (!window.confirm(t('review.stopConfirm'))) return;
    stop.disabled = true;
    window.tpi.review.stop().then(render, () => undefined);
  });
  openPreview.addEventListener('click', () => {
    void window.tpi.review.openPreview().catch(() => undefined);
  });
  openCode.addEventListener('click', () => {
    void window.tpi.review.openCode().catch(() => undefined);
  });

  sessionExtend.addEventListener('click', () => {
    void extendReview();
  });
  void window.tpi.review
    .session()
    .then(applySession)
    .catch(() => undefined);
  window.tpi.review.onSession(applySession);
  setInterval(renderSession, 1_000);

  labelStatic();
  window.tpi.review.onState(render);
  // The screen starts from whatever the main process already knows (a link handled before it loaded).
  void window.tpi.review.state().then(render, () => undefined);

  return {
    open,
    relabel: () => {
      labelStatic();
      render(current);
      renderSession();
    },
  };
}
