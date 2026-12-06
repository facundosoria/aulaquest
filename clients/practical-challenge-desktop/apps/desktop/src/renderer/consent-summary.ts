// The three-point summary shown above the consent text. It is a CONVENIENCE: the text the student
// accepts, and the one that is hashed and sent, is the full one, shown in the disclosure exactly as
// it was loaded. Accepting never depends on the summary.
//
// The summary is a data table keyed by consent version. Each entry records the SHA-256 of the text
// it was written against; `consent-summary.test.ts` checks that hash against the text the app ships
// or the verbatim reference copy, so a summary cannot silently drift from the text it summarizes.
// For a version without an entry no summary is shown. When a consent text changes, review its entry.
import { t, type MessageKey } from './i18n';

interface SummarySource {
  /** SHA-256 (hex) of the exact text this summary was derived from. */
  readonly sourceSha256: string;
  readonly noteKey: MessageKey;
  readonly pointKeys: readonly [
    readonly [MessageKey, MessageKey],
    readonly [MessageKey, MessageKey],
    readonly [MessageKey, MessageKey],
  ];
}

const SUMMARY_SOURCES: Readonly<Record<string, SummarySource>> = {
  // The text the backend serves in production (`4.es.md`), in Spanish; the bundled development
  // text (`consent/consent-4.es.md`) is a verbatim copy of it. It adds the insertions, the device
  // fingerprint and the comparison between students.
  '4': {
    sourceSha256: '7cc82e47571445a29f32a563f0862ca1b24998ab438140fc5d5792c43ff77b0d',
    noteKey: 'consent.summary.note',
    pointKeys: [
      ['consent.point.recorded.title', 'consent.v4.recorded.text'],
      ['consent.point.notRecorded.title', 'consent.v4.notRecorded.text'],
      ['consent.point.who.title', 'consent.v4.who.text'],
    ],
  },
  // The text the backend serves in production (`3.es.md`), in Spanish; the bundled development
  // text (`consent/consent-3.es.md`) is a verbatim copy of it. It adds the preview window.
  '3': {
    sourceSha256: '017e217e617817b1182acda54d84ba3c7cc3ee2e0de3ffd78e78667abab2d011',
    noteKey: 'consent.summary.note',
    pointKeys: [
      ['consent.point.recorded.title', 'consent.v3.recorded.text'],
      ['consent.point.notRecorded.title', 'consent.v3.notRecorded.text'],
      ['consent.point.who.title', 'consent.v3.who.text'],
    ],
  },
  // The text the backend serves in production (`2.es.md`), in Spanish; the bundled development
  // text (`consent/consent-2.es.md`) is a verbatim copy of it.
  '2': {
    sourceSha256: '0920838f83a34cf51e0b60118e38dd6398e0e1bd1f10d322edcd53e3d247d20e',
    noteKey: 'consent.summary.note',
    pointKeys: [
      ['consent.point.recorded.title', 'consent.v2.recorded.text'],
      ['consent.point.notRecorded.title', 'consent.v2.notRecorded.text'],
      ['consent.point.who.title', 'consent.v2.who.text'],
    ],
  },
};

/** Version to the hash of the text its summary was written for (for the drift test). */
export const SUMMARISED_SOURCES: Readonly<Record<string, string>> = Object.fromEntries(
  Object.entries(SUMMARY_SOURCES).map(([version, source]) => [version, source.sourceSha256]),
);

export interface ConsentPoint {
  readonly title: string;
  readonly text: string;
}

export interface ConsentSummary {
  readonly points: readonly ConsentPoint[];
  /** Says it is a summary, and that the full text is what is accepted. */
  readonly note: string;
}

/** The summary for a consent version, or `undefined` when it was not written for that version. */
export function consentSummary(version: string): ConsentSummary | undefined {
  const source = SUMMARY_SOURCES[version];
  if (source === undefined) return undefined;
  return {
    points: source.pointKeys.map(([title, text]) => ({ title: t(title), text: t(text) })),
    note: t(source.noteKey, { version }),
  };
}
