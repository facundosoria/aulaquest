import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  input,
  model,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable } from 'rxjs';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericConfirmModal,
  GenericInput,
  GenericModal,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { httpStatusOf } from '../../../../../core/models/problem-details.model';
import { ToastService } from '../../../../../core/services/toast.service';
import { routeCohortId } from '../../data-access/course-bank';
import { criterionKey, RowKind, WeightedRow } from '../../data-access/open-answer-criteria.rules';
import {
  MAX_CRITERIA,
  MAX_PENALTIES,
  RubricRef,
} from '../../data-access/open-answer-rubric.models';
import {
  MAX_SAVED_RUBRIC_DESCRIPTION,
  MAX_SAVED_RUBRIC_NAME,
  SavedCriterion,
  SavedLibraryKind,
  SavedPenaltySet,
  SavedRubric,
} from '../../data-access/saved-library.models';
import {
  libraryCriterionProblems,
  libraryPenaltyProblems,
  loadCriterion,
  loadPenalty,
  loadPenaltySet,
  loadRubric,
  penaltySetRequest,
  refreshCriterion,
  refreshPenalty,
  rubricRequest,
  unlinkCriteria,
  unlinkPenalties,
  withSavedPenaltyRefs,
  withSavedRefs,
} from '../../data-access/saved-library.rules';
import {
  SavedLibraryService,
  isLibraryRouteMissing,
} from '../../data-access/saved-library.service';
import { FieldErrors, parseBackendError } from '../../data-access/theory-bank.models';
import {
  EditorRow,
  OpenAnswerCriteriaEditorComponent,
} from '../open-answer-criteria-editor/open-answer-criteria-editor.component';
import { SavedLibraryPickerComponent } from '../saved-library-picker/saved-library-picker.component';

/** The i18n branch of the library texts of each kind of row. */
const KEYS: Record<RowKind, string> = {
  criteria: 'theoretical.rubric.library',
  penalties: 'theoretical.rubric.penaltyLibrary',
};

/** A saved rubric or a saved penalty set: what replaces every row at once. */
type SavedSet = SavedRubric | SavedPenaltySet;

/** One problem of a rubric save, with the fix the professor can apply from the dialog. */
interface RubricProblem {
  readonly message: string;
  /** The row it names, from 0, if any. */
  readonly index?: number;
  /** `reload` brings the current version (409); `unlink` saves it as a new criterion (422). */
  readonly fix?: 'reload' | 'unlink';
}

/**
 * The weighted criteria of an open question with the course library (D24 T-R4) around them: load
 * a saved rubric or criterion into the question, save one row as a criterion, or save every row
 * as a rubric, a new one or a new version of the one it came from.
 *
 * With `kind="penalties"` the same, for the penalties of the question and the library of saved
 * penalties and penalty sets: a set has no general instruction, so it only replaces the rows.
 *
 * Loading copies: the question never depends on the library, it only keeps where each copy came
 * from (`savedRubricRef`, `savedCriterionRef`). Saving a rubric again sends the saved id and
 * version of each criterion, so the back reuses it, versions it, or answers 409 when another
 * professor edited it meanwhile; the dialog then offers to bring the current version.
 */
@Component({
  selector: 'app-open-answer-criteria-library',
  imports: [
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericConfirmModal,
    GenericInput,
    GenericModal,
    GenericTextarea,
    OpenAnswerCriteriaEditorComponent,
    OverlayFocusDirective,
    SavedLibraryPickerComponent,
    TPipe,
  ],
  templateUrl: './open-answer-criteria-library.component.html',
  styleUrl: './open-answer-criteria-library.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class OpenAnswerCriteriaLibraryComponent {
  private readonly library = inject(SavedLibraryService);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly cohortId = routeCohortId();

  /** The weighted criteria (or the penalties) of the question. */
  readonly criteria = model<EditorRow[]>([]);
  /** Whether the rows are the weighted criteria or the penalties of the question. */
  readonly kind = input<RowKind>('criteria');
  /** The rows of the other list, for the text total and so a new key does not repeat theirs. */
  readonly otherRows = input<readonly WeightedRow[]>([]);
  /** The general instruction (`gradingInstructions`): a loaded rubric replaces it. */
  readonly generalInstructions = model('');
  /** The predefined rubric of llm-service the instruction was: a loaded rubric drops it. */
  readonly rubricRef = model<RubricRef | null>(null);
  /** The saved rubric (or penalty set) the rows were copied from, if any. */
  readonly savedRubricRef = model<RubricRef | null>(null);
  /** The field problems of the question's save, for the editor. */
  readonly errors = input<FieldErrors>({});

  private readonly editor = viewChild(OpenAnswerCriteriaEditorComponent);

  protected readonly maxName = MAX_SAVED_RUBRIC_NAME;
  protected readonly maxDescription = MAX_SAVED_RUBRIC_DESCRIPTION;

  /** Only a question of a course has a library to use. */
  readonly available = computed(() => this.cohortId() !== undefined);
  protected readonly isPenalties = computed(() => this.kind() === 'penalties');
  /** The i18n branch of the library texts of this kind of row. */
  protected readonly labels = computed(() => KEYS[this.kind()]);
  protected readonly full = computed(
    () => this.criteria().length >= (this.isPenalties() ? MAX_PENALTIES : MAX_CRITERIA),
  );
  /** The saved entries the question already has, so the same one is not added twice. */
  protected readonly takenIds = computed(() =>
    this.criteria().flatMap(each => {
      const ref = this.rowRef(each);
      return ref ? [ref.id] : [];
    }),
  );

  protected readonly pickerOpen = signal(false);
  protected readonly pickerKind = signal<SavedLibraryKind>('rubric');

  /** The rubric (or set) waiting for the professor to confirm it replaces the current rows. */
  protected readonly pendingRubric = signal<SavedSet | null>(null);
  protected readonly replaceOpen = signal(false);

  protected readonly savingRow = signal<number | null>(null);
  /** Why saving one row failed, shown under the criteria. */
  protected readonly rowFailure = signal('');

  protected readonly saveOpen = signal(false);
  protected readonly saving = signal(false);
  protected readonly rubricName = signal('');
  protected readonly rubricDescription = signal('');
  /** The name of the rubric the criteria came from, once read; empty when unknown or gone. */
  protected readonly originName = signal('');
  /**
   * Updating overwrites the rubric the criteria came from, so it is offered only while the name is
   * still that rubric's: a different name means another rubric, which is saved as a new one.
   */
  protected readonly canUpdateOrigin = computed(
    () =>
      this.savedRubricRef() !== null &&
      this.originName() !== '' &&
      this.rubricName().trim() === this.originName(),
  );
  protected readonly rubricFieldErrors = signal<FieldErrors>({});
  protected readonly rubricProblems = signal<readonly RubricProblem[]>([]);

  /**
   * The professor asked to look in the library for a rubric or a loose criterion: "Load a saved
   * rubric" and "Add a saved criterion", side by side in the criteria actions. For the penalties
   * the rubric is a penalty set and the criterion a penalty.
   * @param kind what to look for: `rubric` (the whole set) or `criterion` (one row)
   */
  openPicker(kind: 'rubric' | 'criterion'): void {
    const penalties = this.isPenalties();
    this.pickerKind.set(
      kind === 'rubric' ? (penalties ? 'penaltySet' : 'rubric') : penalties ? 'penalty' : kind,
    );
    this.pickerOpen.set(true);
  }

  /**
   * The library entry a row was copied from: a saved criterion or a saved penalty.
   * @param row the row
   * @returns its reference, if any
   */
  private rowRef(row: EditorRow): RubricRef | undefined {
    return this.isPenalties() ? row.savedPenaltyRef : row.savedCriterionRef;
  }

  /** A rubric was picked: it goes straight in, unless it would replace what the professor wrote. */
  protected pickRubric(rubric: SavedSet): void {
    const instructions = this.isPenalties() ? '' : this.generalInstructions().trim();
    if (this.criteria().length === 0 && instructions === '') {
      this.applyRubric(rubric);
      return;
    }
    this.pendingRubric.set(rubric);
    this.replaceOpen.set(true);
  }

  protected confirmReplace(): void {
    const rubric = this.pendingRubric();
    this.pendingRubric.set(null);
    if (rubric) {
      this.applyRubric(rubric);
    }
  }

  private applyRubric(rubric: SavedSet): void {
    if ('penalties' in rubric) {
      const loaded = loadPenaltySet(rubric);
      this.criteria.set(loaded.penalties);
      this.savedRubricRef.set(loaded.savedPenaltySetRef);
      this.toast.success(this.i18n.t(`${this.labels()}.loadedRubric`, { name: rubric.name }));
      return;
    }
    const loaded = loadRubric(rubric);
    this.criteria.set(loaded.criteria);
    this.generalInstructions.set(loaded.gradingInstructions);
    // The instruction is no longer the predefined text of llm-service.
    this.rubricRef.set(null);
    this.savedRubricRef.set(loaded.savedRubricRef);
    this.toast.success(this.i18n.t(`${this.labels()}.loadedRubric`, { name: rubric.name }));
  }

  /**
   * A loose criterion (or penalty, which has the same shape) was picked: a new row with what is
   * left of the weight, and a key that repeats no row of either list.
   */
  protected pickCriterion(saved: SavedCriterion): void {
    if (this.takenIds().includes(saved.id)) {
      return;
    }
    const row: EditorRow = this.isPenalties()
      ? loadPenalty(saved, this.criteria(), this.otherRows())
      : this.keyApartFromOthers(loadCriterion(saved, this.criteria()));
    const editor = this.editor();
    if (editor) {
      editor.append(row);
    } else if (!this.full()) {
      this.criteria.set([...this.criteria(), row]);
    }
  }

  /**
   * Changes the key of a criterion loaded from the library only if a penalty already has it: the
   * back does not take the same key in both lists.
   * @param row the criterion as loaded
   * @returns the same criterion, with a key no other row has
   */
  private keyApartFromOthers(row: EditorRow): EditorRow {
    const taken = [...this.criteria(), ...this.otherRows()].map(each => each.key);
    return taken.includes(row.key) ? { ...row, key: criterionKey(row.key, taken) } : row;
  }

  /**
   * Saves one row as a loose criterion of the library, or as a new version of the one it came
   * from. The row then points to what was saved.
   * @param index the row
   */
  protected saveRow(index: number): void {
    const cohortId = this.cohortId();
    const row = this.criteria()[index];
    if (!cohortId || !row || this.savingRow() !== null) {
      return;
    }
    const request = { key: row.key, name: row.name.trim(), description: row.description.trim() };
    const ref = this.rowRef(row);
    const call: Observable<SavedCriterion> = this.isPenalties()
      ? ref
        ? this.library.updatePenalty(cohortId, ref.id, request)
        : this.library.createPenalty(cohortId, request)
      : ref
        ? this.library.updateCriterion(cohortId, ref.id, request)
        : this.library.createCriterion(cohortId, request);
    this.savingRow.set(index);
    this.rowFailure.set('');
    call.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: saved => {
        this.savingRow.set(null);
        const savedRef = { id: saved.id, version: saved.version };
        this.criteria.set(
          this.criteria().map((each, i) =>
            i !== index
              ? each
              : this.isPenalties()
                ? { ...each, savedPenaltyRef: savedRef }
                : { ...each, savedCriterionRef: savedRef },
          ),
        );
        this.toast.success(this.i18n.t(`${this.labels()}.savedCriterion`, { name: saved.name }));
      },
      error: (error: unknown) => {
        this.savingRow.set(null);
        this.rowFailure.set(
          this.i18n.t(`${this.labels()}.criterionFailed`, {
            position: index + 1,
            reason: this.reasonOf(error),
          }),
        );
      },
    });
  }

  /** Opens the dialog that saves every row as a rubric; with an origin, it brings its name. */
  protected openSaveRubric(): void {
    this.rubricFieldErrors.set({});
    this.rubricProblems.set([]);
    this.rubricName.set('');
    this.rubricDescription.set('');
    this.originName.set('');
    this.saveOpen.set(true);
    const cohortId = this.cohortId();
    const origin = this.savedRubricRef();
    if (cohortId && origin) {
      // error-toast-exempt: a set gone from the library is still saved as a new one, nothing to tell.
      const read: Observable<SavedSet> = this.isPenalties()
        ? this.library.getPenaltySet(cohortId, origin.id) // error-toast-exempt: same quiet read
        : this.library.getRubric(cohortId, origin.id);
      read.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
        next: rubric => {
          this.originName.set(rubric.name.trim());
          // Only when the professor has not started typing.
          if (this.rubricName() === '') {
            this.rubricName.set(rubric.name);
            this.rubricDescription.set(rubric.description ?? '');
          }
        },
        // A rubric gone from the library is still saved as a new one.
        error: () => undefined,
      });
    }
  }

  /**
   * Saves the criteria of the question as a rubric of the library.
   * @param mode `update` makes a new version of the rubric they came from; `create` a new one
   */
  protected saveRubric(mode: 'create' | 'update'): void {
    const cohortId = this.cohortId();
    const origin = this.savedRubricRef();
    if (!cohortId || this.saving() || (mode === 'update' && !this.canUpdateOrigin())) {
      return;
    }
    const draft = { name: this.rubricName(), description: this.rubricDescription() };
    const update = mode === 'update' && origin ? origin.id : null;
    let call: Observable<SavedSet>;
    if (this.isPenalties()) {
      const request = penaltySetRequest(draft, this.criteria());
      call = update
        ? this.library.updatePenaltySet(cohortId, update, request)
        : this.library.createPenaltySet(cohortId, request);
    } else {
      const request = rubricRequest(draft, this.criteria(), this.generalInstructions());
      call = update
        ? this.library.updateRubric(cohortId, update, request)
        : this.library.createRubric(cohortId, request);
    }
    this.saving.set(true);
    this.rubricFieldErrors.set({});
    this.rubricProblems.set([]);
    call.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: rubric => {
        this.saving.set(false);
        this.criteria.set(
          'penalties' in rubric
            ? withSavedPenaltyRefs(this.criteria(), rubric)
            : withSavedRefs(this.criteria(), rubric),
        );
        this.savedRubricRef.set({ id: rubric.id, version: rubric.version });
        this.saveOpen.set(false);
        const key = this.labels();
        this.toast.success(
          this.i18n.t(mode === 'update' ? `${key}.updatedRubric` : `${key}.savedRubric`, {
            name: rubric.name,
            version: rubric.version,
          }),
        );
      },
      error: (error: unknown) => {
        this.saving.set(false);
        this.showRubricFailure(error);
      },
    });
  }

  /**
   * Applies the fix of one problem: brings the current version of a criterion another professor
   * edited (409), or unlinks one gone from the library so it is saved as new (422).
   */
  protected fix(problem: RubricProblem): void {
    const index = problem.index;
    if (index === undefined) {
      return;
    }
    const penalties = this.isPenalties();
    if (problem.fix === 'unlink') {
      const rows = new Set([index]);
      this.criteria.set(
        penalties ? unlinkPenalties(this.criteria(), rows) : unlinkCriteria(this.criteria(), rows),
      );
      this.dropProblem(problem);
      return;
    }
    const cohortId = this.cohortId();
    const row = this.criteria()[index];
    const ref = row ? this.rowRef(row) : undefined;
    if (problem.fix !== 'reload' || !cohortId || !ref) {
      return;
    }
    (penalties
      ? this.library.getPenalty(cohortId, ref.id)
      : this.library.getCriterion(cohortId, ref.id)
    )
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: saved => {
          this.criteria.set(
            penalties
              ? refreshPenalty(this.criteria(), index, saved)
              : refreshCriterion(this.criteria(), index, saved),
          );
          this.dropProblem(problem);
        },
        error: (error: unknown) =>
          this.rubricProblems.set([
            ...this.rubricProblems().filter(each => each !== problem),
            { message: this.reasonOf(error), index },
          ]),
      });
  }

  private dropProblem(problem: RubricProblem): void {
    this.rubricProblems.set(this.rubricProblems().filter(each => each !== problem));
  }

  /** Sorts the problems of a failed rubric save: its own fields, each row, and the rest. */
  private showRubricFailure(error: unknown): void {
    const status = httpStatusOf(error);
    if (status === 404 || status === 403) {
      this.rubricProblems.set([{ message: this.reasonOf(error) }]);
      return;
    }
    const parsed = parseBackendError(this.i18n, error);
    const penalties = this.isPenalties();
    const rowField = penalties ? /^penalties\[(\d+)\]\.\w+$/ : /^criteria\[(\d+)\]\.\w+$/;
    const fixes = new Map(
      (penalties ? libraryPenaltyProblems(error) : libraryCriterionProblems(error)).map(each => [
        each.index,
        each.code.endsWith('.version_stale')
          ? ('reload' as const)
          : each.code.endsWith('.version_required')
            ? undefined
            : ('unlink' as const),
      ]),
    );
    const own: FieldErrors = {};
    const problems: RubricProblem[] = [];
    for (const [field, message] of Object.entries(parsed.fieldErrors)) {
      const row = rowField.exec(field);
      if (field === 'name' || field === 'description') {
        own[field] = message;
      } else if (row) {
        const index = Number(row[1]);
        const fix = fixes.get(index);
        problems.push({
          message: this.i18n.t(`${this.labels()}.rowProblem`, {
            position: index + 1,
            reason: message,
          }),
          index,
          ...(fix ? { fix } : {}),
        });
      } else {
        problems.push({ message });
      }
    }
    if (parsed.generalError) {
      problems.push({ message: parsed.generalError });
    }
    this.rubricFieldErrors.set(own);
    this.rubricProblems.set(
      problems.length || Object.keys(own).length
        ? problems
        : [{ message: this.i18n.t(`${this.labels()}.rubricFailed`) }],
    );
  }

  /** A short reason for a failed library call: permissions first, then what the back said. */
  private reasonOf(error: unknown): string {
    const status = httpStatusOf(error);
    const key = this.labels();
    if (status === 404) {
      return this.i18n.t(
        isLibraryRouteMissing(error) ? `${key}.unavailable` : `${key}.notProfessor`,
      );
    }
    if (status === 403) {
      return this.i18n.t(`${key}.noWrite`);
    }
    const parsed = parseBackendError(this.i18n, error);
    return (
      [...Object.values(parsed.fieldErrors), parsed.generalError].filter(Boolean).join('; ') ||
      this.i18n.t(`${key}.rubricFailed`)
    );
  }

  protected fixLabel(problem: RubricProblem): string {
    const position = (problem.index ?? 0) + 1;
    const key = this.labels();
    return this.i18n.t(problem.fix === 'reload' ? `${key}.reload` : `${key}.unlink`, { position });
  }
}
