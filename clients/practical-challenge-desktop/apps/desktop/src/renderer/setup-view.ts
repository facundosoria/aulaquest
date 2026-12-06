import { t, type MessageKey } from './i18n';
import type { SetupStepRow } from './setup-status';

// The label is a key, worded on every draw: the list follows a change of language.
const ICONS: Readonly<
  Record<SetupStepRow['status'], { glyph: string; label: MessageKey; css: string }>
> = {
  pending: { glyph: '•', label: 'prepare.status.pending', css: 'pending' },
  active: { glyph: '…', label: 'prepare.status.active', css: 'active' },
  done: { glyph: '✓', label: 'prepare.status.done', css: 'pass' },
  failed: { glyph: '✕', label: 'prepare.status.failed', css: 'fail' },
  skipped: { glyph: '–', label: 'prepare.status.skipped', css: 'skipped' },
};

/** Fills the step list. Text only: no HTML is ever injected. */
export function renderSetupSteps(list: HTMLElement, steps: readonly SetupStepRow[]): void {
  list.replaceChildren(
    ...steps.map((step) => {
      const icon = ICONS[step.status];
      const item = document.createElement('li');
      item.className = `check check--${icon.css}`;

      const badge = document.createElement('span');
      badge.className = 'check__icon';
      badge.textContent = icon.glyph;
      badge.setAttribute('role', 'img');
      badge.setAttribute('aria-label', t(icon.label));

      const body = document.createElement('div');
      body.className = 'check__body';
      const title = document.createElement('div');
      title.className = 'check__title';
      title.textContent = step.label;
      body.append(title);
      if (step.detail !== undefined) {
        const detail = document.createElement('div');
        detail.className = 'check__detail';
        detail.textContent = step.detail;
        body.append(detail);
      }
      item.append(badge, body);
      return item;
    }),
  );
}
