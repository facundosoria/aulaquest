import { VpcrSeverity } from '../data-access/review-challenge.models';

/** Tone a severity badge takes; the same union the kit's `GenericBadge` accepts. */
export type VpcrSeverityTone = 'danger' | 'gold' | 'secondary' | 'neutral';

/**
 * Badge tone of a severity, the four levels in descending weight. One definition for every VPCR
 * screen, so a comment keeps the same colour while the student writes it, after sending it and in
 * the teacher's view.
 */
export const vpcrSeverityTone = (severity: VpcrSeverity | null | undefined): VpcrSeverityTone => {
  if (severity === 'BLOCKER') return 'danger';
  if (severity === 'MAJOR') return 'gold';
  if (severity === 'MINOR') return 'secondary';
  return 'neutral';
};

/** Translation key of a severity; a comment without one falls back to the plain label. */
export const vpcrSeverityLabelKey = (severity: VpcrSeverity | null | undefined): string =>
  severity
    ? `vpcr.severity${severity.charAt(0)}${severity.slice(1).toLowerCase()}`
    : 'vpcr.severity';
