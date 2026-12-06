import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  input,
  model,
  output,
  signal,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { Observable } from 'rxjs';

import {
  GenericButtonStyle,
  GenericCallout,
  GenericEmptyState,
  GenericModal,
  GenericPagination,
  GenericSearchField,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../../core/a11y/pagination-announcer.directive';
import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../../core/pagination';
import { httpStatusOf } from '../../../../../core/models/problem-details.model';
import {
  SavedCriterion,
  SavedLibraryKind,
  SavedLibraryPage,
  SavedPenalty,
  SavedPenaltySet,
  SavedRubric,
} from '../../data-access/saved-library.models';
import {
  SavedLibraryService,
  isLibraryRouteMissing,
} from '../../data-access/saved-library.service';

/** Results per page: enough to pick from without scrolling the dialog much. */
/** How long the search waits after the last key, so it does not ask on every letter. */
const SEARCH_DELAY_MS = 300;

type LibraryEntry = SavedCriterion | SavedRubric | SavedPenaltySet;

/** The rows a set shows under its name: the criteria of a rubric or the penalties of a set. */
interface SetRows {
  readonly name: string;
  readonly rows: readonly {
    readonly key: string;
    readonly name: string;
    readonly weight: number;
  }[];
}

/** Whether an entry of the library is a rubric (it has criteria) or a loose criterion. */
const isSet = (entry: LibraryEntry): entry is SavedRubric | SavedPenaltySet =>
  'criteria' in entry || 'penalties' in entry;

/** Whether a kind looks for the penalties' library instead of the criteria's. */
const isPenaltyKind = (kind: SavedLibraryKind): boolean =>
  kind === 'penalty' || kind === 'penaltySet';

/**
 * The search of the course library (D24 T-R4), in a dialog: the professor looks for a saved
 * criterion or rubric by name and picks one. Picking only says which: the caller copies it into
 * the question. A 404 means the person is not a professor of the course.
 */
@Component({
  selector: 'app-saved-library-picker',
  imports: [
    AnnouncePaginationDirective,
    GenericButtonStyle,
    GenericCallout,
    GenericEmptyState,
    GenericModal,
    GenericPagination,
    GenericSearchField,
    GenericSkeleton,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './saved-library-picker.component.html',
  styleUrl: './saved-library-picker.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SavedLibraryPickerComponent {
  private readonly library = inject(SavedLibraryService);
  private readonly i18n = inject(I18nPort);

  /** Whether the dialog is open. */
  readonly open = model(false);
  /** Which search: loose criteria or whole rubrics. */
  readonly kind = input.required<SavedLibraryKind>();
  /** The course whose library it searches. */
  readonly cohortId = input.required<string>();
  /** Saved criteria the question already has: they show but cannot be picked again. */
  readonly takenIds = input<readonly string[]>([]);

  /** A loose criterion was picked. */
  readonly pickedCriterion = output<SavedCriterion>();
  /** A rubric was picked. */
  readonly pickedRubric = output<SavedRubric>();
  /** A loose penalty was picked. */
  readonly pickedPenalty = output<SavedPenalty>();
  /** A penalty set was picked. */
  readonly pickedPenaltySet = output<SavedPenaltySet>();

  /** The i18n branch of the texts: the criteria's library or the penalties'. */
  protected readonly labels = computed(() =>
    isPenaltyKind(this.kind()) ? 'theoretical.rubric.penaltyLibrary' : 'theoretical.rubric.library',
  );
  /** Whether the search lists whole sets (rubrics or penalty sets) instead of loose rows. */
  protected readonly listsSets = computed(
    () => this.kind() === 'rubric' || this.kind() === 'penaltySet',
  );

  protected readonly pageSize = persistedPageSize(PAGE_SIZE.list);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;

  /** What the search box holds; the search follows it after a short pause. */
  protected readonly typed = signal('');
  private readonly query = signal('');
  protected readonly page = signal(0);
  private timer: ReturnType<typeof setTimeout> | undefined;

  /** A new page size always restarts from the first page. */
  protected onPageSizeChange(size: number): void {
    this.pageSize.set(size);
    this.page.set(0);
  }

  protected readonly results = rxResource({
    // Nothing is asked while the dialog is closed or outside a course.
    params: () =>
      this.open() && this.cohortId()
        ? {
            kind: this.kind(),
            cohortId: this.cohortId(),
            q: this.query(),
            page: this.page(),
            size: this.pageSize(),
          }
        : undefined,
    stream: ({ params }): Observable<SavedLibraryPage<LibraryEntry>> => {
      const search = { q: params.q, page: params.page, size: params.size };
      switch (params.kind) {
        case 'rubric':
          return this.library.searchRubrics(params.cohortId, search);
        case 'penalty':
          return this.library.searchPenalties(params.cohortId, search);
        case 'penaltySet':
          return this.library.searchPenaltySets(params.cohortId, search);
        default:
          return this.library.searchCriteria(params.cohortId, search);
      }
    },
  });

  protected readonly entries = computed(
    (): readonly LibraryEntry[] => this.results.value()?.content ?? [],
  );
  protected readonly total = computed(() => this.results.value()?.totalElements ?? 0);

  /** The message of a failed search: not a professor of the course (404), or any other failure. */
  protected readonly failure = computed((): string => {
    const error = this.results.error();
    if (!error) {
      return '';
    }
    const key = this.labels();
    if (httpStatusOf(error) !== 404) {
      return this.i18n.t(`${key}.searchFailed`);
    }
    return this.i18n.t(isLibraryRouteMissing(error) ? `${key}.unavailable` : `${key}.notProfessor`);
  });

  protected readonly title = computed(() =>
    this.i18n.t(`${this.labels()}.${this.listsSets() ? 'pickRubricTitle' : 'pickCriterionTitle'}`),
  );

  constructor() {
    inject(DestroyRef).onDestroy(() => clearTimeout(this.timer));
  }

  /** The professor typed in the search box: it searches from the first page after a pause. */
  protected search(text: string): void {
    this.typed.set(text);
    clearTimeout(this.timer);
    this.timer = setTimeout(() => {
      this.page.set(0);
      this.query.set(text);
    }, SEARCH_DELAY_MS);
  }

  /** Whether a loose criterion is already in the question (any version of it). */
  protected taken(entry: LibraryEntry): boolean {
    return !isSet(entry) && this.takenIds().includes(entry.id);
  }

  protected pick(entry: LibraryEntry): void {
    if (this.taken(entry)) {
      return;
    }
    if ('penalties' in entry) {
      this.pickedPenaltySet.emit(entry);
    } else if ('criteria' in entry) {
      this.pickedRubric.emit(entry);
    } else if (isPenaltyKind(this.kind())) {
      this.pickedPenalty.emit(entry);
    } else {
      this.pickedCriterion.emit(entry);
    }
    this.open.set(false);
  }

  /**
   * The rows of a set, to list them under its name.
   * @param entry one result
   * @returns its name and rows, or null for a loose criterion or penalty
   */
  protected rowsOf(entry: LibraryEntry): SetRows | null {
    if ('penalties' in entry) {
      return { name: entry.name, rows: entry.penalties };
    }
    return 'criteria' in entry ? { name: entry.name, rows: entry.criteria } : null;
  }

  protected retry(): void {
    this.results.reload();
  }

  /** Clears the search, so the next opening starts from the whole library. */
  protected reset(): void {
    clearTimeout(this.timer);
    this.typed.set('');
    this.query.set('');
    this.page.set(0);
  }
}
