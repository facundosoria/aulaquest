// Progress of the environment preparation, for the bar of step 4. Pure.
//
// What the core reports today: which of the six steps is active, and inside the image step
// `done`/`total` images. `bytesDone`/`bytesTotal` exist in the model but no producer fills them yet,
// so the bar falls back to the image count and, failing that, to the steps. When the bytes arrive
// the bar uses them with no change here.
import type { SetupDetail, SetupStepId, SetupView } from '@tpi/core';
import { decimalMark, t, type MessageKey } from './i18n';

export interface SetupProgress {
  /** 0 to 100, whole number; never goes down as steps complete. */
  readonly percent: number;
  /** What is happening now, as a sentence for the student. */
  readonly label: string;
  /** `640 MB de 1,1 GB`, `imagen 2 de 4`, `42%`; empty when nothing measurable is known. */
  readonly valueText: string;
}

const STEP_COUNT = 6;

/** `640 MB`, `1,1 GB`: binary units with the decimal mark of the current language. */
export function formatBytes(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return '0 B';
  const units = ['B', 'KB', 'MB', 'GB', 'TB'] as const;
  let value = bytes;
  let unit = 0;
  while (value >= 1024 && unit < units.length - 1) {
    value /= 1024;
    unit += 1;
  }
  const digits = unit === 0 || value >= 100 ? 0 : 1;
  return `${value.toFixed(digits).replace('.', decimalMark())} ${units[unit] ?? 'B'}`;
}

/** Fraction (0 to 1) of the active step, when the detail says enough to tell. */
function fractionWithinStep(detail: SetupDetail | undefined): number | undefined {
  if (detail === undefined) return undefined;
  switch (detail.kind) {
    case 'images': {
      if (detail.total <= 0) return undefined;
      const bytes =
        detail.bytesTotal !== undefined && detail.bytesTotal > 0 && detail.bytesDone !== undefined
          ? Math.min(1, detail.bytesDone / detail.bytesTotal)
          : 0;
      return Math.min(1, (detail.done + bytes) / detail.total);
    }
    case 'repository':
      return detail.percent === undefined ? undefined : Math.min(1, detail.percent / 100);
    case 'editor':
    case 'activation':
      return undefined;
  }
}

function valueTextOf(detail: SetupDetail | undefined): string {
  if (detail === undefined) return '';
  switch (detail.kind) {
    case 'images': {
      if (detail.total <= 0) return '';
      const count = t('prepare.detail.imageCount', {
        done: Math.min(detail.total, detail.current === undefined ? detail.done : detail.done + 1),
        total: detail.total,
      });
      if (
        detail.bytesTotal !== undefined &&
        detail.bytesTotal > 0 &&
        detail.bytesDone !== undefined
      ) {
        return `${count} · ${t('prepare.detail.bytes', { done: formatBytes(detail.bytesDone), total: formatBytes(detail.bytesTotal) })}`;
      }
      return count;
    }
    case 'repository':
      return detail.percent === undefined ? '' : `${String(Math.round(detail.percent))}%`;
    case 'editor':
    case 'activation':
      return '';
  }
}

/** The sentence for the step that is running. */
export function nowLabel(step: SetupStepId): string {
  return t(`prepare.now.${step}` satisfies MessageKey);
}

/** Progress of a running preparation. `undefined` when there is no active step to measure. */
export function setupProgress(view: SetupView): SetupProgress | undefined {
  const active = view.steps.find((step) => step.status === 'active');
  if (active === undefined) return undefined;
  const finished = view.steps.filter(
    (step) => step.status === 'done' || step.status === 'skipped',
  ).length;
  const within = fractionWithinStep(view.detail) ?? 0;
  const percent = Math.min(99, Math.round(((finished + within) / STEP_COUNT) * 100));
  return { percent, label: nowLabel(active.id), valueText: valueTextOf(view.detail) };
}
