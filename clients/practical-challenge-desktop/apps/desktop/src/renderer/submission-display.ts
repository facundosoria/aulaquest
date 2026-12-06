import { t } from './i18n';

/** A submission as the student reads it: when it was received and its short receipt. */
export interface SubmissionDisplay {
  /** "Recibimos tu entrega el 23/10 a las 13:25." in the local time zone. */
  readonly received: string;
  /** "Comprobante: 4468856.", the short id git uses for the frozen commit; absent without one. */
  readonly receipt: string | undefined;
}

const pad = (value: number): string => String(value).padStart(2, '0');

/**
 * Describes a submission without the full commit SHA, which students read as a meaningless long id.
 * @param submittedAt ISO-8601 instant the backend froze the attempt (or the local one it was confirmed)
 * @param sha the frozen commit, if the backend returned it
 */
export function submissionDisplay(submittedAt: string, sha?: string): SubmissionDisplay {
  const at = new Date(submittedAt);
  return {
    received: t('workbench.submit.received', {
      date: `${pad(at.getDate())}/${pad(at.getMonth() + 1)}`,
      time: `${pad(at.getHours())}:${pad(at.getMinutes())}`,
    }),
    receipt: sha ? t('workbench.submit.receipt', { receipt: sha.slice(0, 7) }) : undefined,
  };
}
