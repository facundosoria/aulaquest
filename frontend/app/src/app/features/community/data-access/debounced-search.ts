import { computed, signal } from '@angular/core';

/** Search terms shorter than this do not reach the backend on their own. */
export const SEARCH_MIN_LENGTH = 2;

/** Longest term sent to the backend, which refuses a longer one. */
export const SEARCH_MAX_LENGTH = 200;

/** Pause after the last keystroke before searching, so it does not search per key. */
export const SEARCH_DEBOUNCE_MS = 350;

/**
 * Search field of a moderation list: a typed term is applied once it reaches
 * {@link SEARCH_MIN_LENGTH} and the user stops typing for {@link SEARCH_DEBOUNCE_MS}; Enter
 * applies the term as it stands, however short. The applied term goes to `apply`, which
 * hands it to the store that owns the query.
 *
 * It is a plain class, not a service, so one page can hold one per list (reports and audit).
 * The owner calls {@link cancel} when it is destroyed.
 */
export class DebouncedSearch {
  /** Raw text of the field; the applied term lives in the store. */
  readonly input = signal('');

  /** Whether a typed term is waiting for the debounce before it reaches the backend. */
  readonly pending = signal(false);

  /**
   * Term confirmed with Enter, kept beside the typed one: a one-letter term searches only
   * once the user asks for it. Any keystroke drops it, so typing on afterwards (even the
   * same letter again) goes back to the automatic rule.
   */
  private readonly submitted = signal('');

  /** Term asked to the backend: the auto-applied one, or the shorter term confirmed with Enter. */
  readonly applied = computed(() => {
    const term = this.input().trim().slice(0, SEARCH_MAX_LENGTH);
    if (this.submitted() === term) return term;
    return term.length >= SEARCH_MIN_LENGTH ? term : '';
  });

  private timer: ReturnType<typeof setTimeout> | null = null;

  /** @param apply Receives the term to search, already trimmed; empty means no search. */
  constructor(private readonly apply: (term: string) => void) {}

  /** The user typed: applies the term after the debounce. */
  change(value: string): void {
    this.input.set(value);
    this.submitted.set('');
    this.cancel();
    this.pending.set(true);
    this.timer = setTimeout(() => {
      this.timer = null;
      this.pending.set(false);
      this.apply(this.applied());
    }, SEARCH_DEBOUNCE_MS);
  }

  /** The user pressed Enter: searches at once, even below the automatic minimum. */
  submit(value: string): void {
    this.cancel();
    this.input.set(value);
    this.submitted.set(value.trim());
    this.apply(this.applied());
  }

  /** Empties the field and drops the search. */
  clear(): void {
    this.cancel();
    this.input.set('');
    this.submitted.set('');
    this.apply('');
  }

  /** Drops a search still waiting for the debounce. */
  cancel(): void {
    if (this.timer !== null) clearTimeout(this.timer);
    this.timer = null;
    this.pending.set(false);
  }
}
