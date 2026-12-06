import { TechnologyKind, TechnologyOption } from './technology-selection.models';

/**
 * How a row of the pick is offered right now, always derived from the current selection:
 * - `available`: it can be ticked, or it already is.
 * - `exclusive`: a SQL-only exercise is on, so no other technology can join it (never under a
 *   single-language type, where a new tick replaces SQL).
 * - `needs-java`: the H2 persistence row of a project that is not Java.
 * - `not-offered`: the catalog publishes no H2 persistence, so SQL is only a query.
 * - `unavailable`: the backend published a reason for it.
 */
export type TechnologyPickState =
  'available' | 'exclusive' | 'needs-java' | 'not-offered' | 'unavailable';

/** One row of the pick, as the screens draw it. */
export interface TechnologyPickRow {
  /** Catalog id the row is drawn for. */
  readonly id: string;
  /** Catalog id a click toggles: next to Java, SQL is the H2 persistence of the project. */
  readonly toggleId: string;
  /** Catalog id that, ticked, means this row is on. */
  readonly checkedId: string;
  /** What the row runs as; the SQL row next to Java runs as `persistence`. */
  readonly kind: TechnologyKind;
  /** Catalog id the icon shows: the SQL row keeps the database symbol in both modes. */
  readonly iconId: string;
  /** Which fieldset the row belongs to: a language or framework, or the database of the pick. */
  readonly group: 'application' | 'database';
  readonly available: boolean;
  readonly checked: boolean;
  /** The SQL row standing for the H2 persistence of a Java project. */
  readonly persistence: boolean;
  readonly state: TechnologyPickState;
  /** Backend reason, when it published one; `''` when it gave none. */
  readonly reason: string | null;
}

/** Everything the pick needs to say how each row is offered. */
export interface TechnologyPickInput {
  readonly options: readonly TechnologyOption[];
  readonly selection: readonly string[];
  /** A type that shows one file: SQL is the language of that file, not a query challenge. */
  readonly single: boolean;
  /** Backend reason per catalog id, `null` when the technology can be picked. */
  readonly reasons: Readonly<Record<string, string | null>>;
}

/**
 * Reads the rows of the pick from the current selection, never from a flag kept elsewhere. SQL is
 * one row that changes what it means: alone it is a SQL query challenge, and next to Java it is the
 * H2 database of the project. H2 has no row of its own while SQL exists, because the SQL row is it.
 * @param input catalog options, the current pick, the single-file mode and the backend reasons
 * @returns one row per catalog entry that the screen draws, in catalog order
 */
export function technologyPickRows(input: TechnologyPickInput): readonly TechnologyPickRow[] {
  const { options, selection, single, reasons } = input;
  const sql = options.find(option => option.kind === 'neutral');
  const h2 = options.find(option => option.kind === 'persistence');
  const hasJava = options.some(
    option => option.language === 'JAVA' && selection.includes(option.id),
  );
  const sqlTicked = sql != null && selection.includes(sql.id);
  const h2Ticked = h2 != null && selection.includes(h2.id);
  const hasOtherPick = selection.some(id => id !== sql?.id);
  // Next to Java, SQL is the project's database. An H2 already ticked keeps standing for it even
  // while the catalog loads or Java is being replaced, so the author can always untick it.
  const persistence = !single && sql != null && h2 != null && (hasJava || h2Ticked);

  return options.flatMap((option): TechnologyPickRow[] => {
    if (option.kind === 'persistence' && sql != null && !single) return [];
    const reason = reasonOf(option, reasons);
    const row = (
      toggleId: string,
      checkedId: string,
      kind: TechnologyKind,
      state: TechnologyPickState,
      isPersistence = false,
    ): TechnologyPickRow => ({
      id: option.id,
      toggleId,
      checkedId,
      kind,
      iconId: option.id,
      group: option.kind === 'neutral' ? 'database' : 'application',
      available: option.available,
      checked: selection.includes(checkedId),
      persistence: isPersistence,
      state,
      reason: state === 'unavailable' ? reason : null,
    });

    if (option.kind === 'neutral' && !single) {
      if (persistence && h2 != null) {
        // The row draws the H2 entry, so the availability that decides whether SQL can be the
        // project database is H2's, not the query capability's own.
        const h2Reason = reasonOf(h2, reasons);
        const state: TechnologyPickState =
          sqlTicked || h2Ticked ? 'available' : h2Reason !== null ? 'unavailable' : 'available';
        const persistenceRow = row(option.id, h2.id, 'persistence', state, true);
        return [{ ...persistenceRow, reason: state === 'unavailable' ? h2Reason : null }];
      }
      const state: TechnologyPickState = sqlTicked
        ? 'available'
        : hasJava
          ? 'not-offered'
          : hasOtherPick
            ? 'needs-java'
            : 'available';
      return [row(option.id, option.id, option.kind, state)];
    }

    if (option.kind === 'persistence') {
      const state: TechnologyPickState = selection.includes(option.id)
        ? 'available'
        : !hasJava
          ? 'needs-java'
          : reason !== null
            ? 'unavailable'
            : 'available';
      return [row(option.id, option.id, option.kind, state)];
    }

    // Under a single-language type SQL is the language of the file, not a SQL-alone exercise:
    // ticking another language replaces it instead of being refused.
    const state: TechnologyPickState = selection.includes(option.id)
      ? 'available'
      : sqlTicked && !single
        ? 'exclusive'
        : reason !== null
          ? 'unavailable'
          : 'available';
    return [row(option.id, option.id, option.kind, state)];
  });
}

/** The reason the backend published for an entry, `null` when it can be picked. */
function reasonOf(
  option: TechnologyOption,
  reasons: Readonly<Record<string, string | null>>,
): string | null {
  if (option.id in reasons) return reasons[option.id] ?? null;
  return option.available ? null : (option.reason ?? '');
}
