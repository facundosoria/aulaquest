import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  ElementRef,
  inject,
  Injector,
  input,
  OnInit,
  signal,
  viewChild,
  viewChildren,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericConfirmModal,
  GenericPageLoading,
  GenericTooltip,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { errorCodeMessage } from '../../../../../core/http';
import { ToastService } from '../../../../../core/services/toast.service';

import { LeaveConfirmable } from '../../../../../core/guards/unsaved-changes.guard';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import {
  cohortContextAiPermission,
  cohortContextAiUnreadable,
} from '../../../utils/course-ai-permission';

import {
  FieldErrors,
  ImpactSummary,
  needsConfirmation,
  recalculatesNothing,
  parseBackendError,
  hasAffectedDeliveries,
  summarizeImpacts,
  TheoryItem,
  TheoryItemRequest,
  TheoryItemType,
} from '../../data-access/theory-bank.models';
import { bankUrl, routeCohortId } from '../../data-access/course-bank';
import {
  CATEGORY_READ_ONLY_KEY,
  ItemCategory,
  isCategoryReadOnly,
} from '../../data-access/item-category.models';
import { ItemCategoryService } from '../../data-access/item-category.service';
import { TheoryBankService } from '../../data-access/theory-bank.service';
import { challengeErrorStatus } from '../../../data-access/challenge-error-message';
import { ItemCategoryPickerComponent } from '../../ui/item-category-picker/item-category-picker.component';
import {
  EDITABLE_THEORY_ITEM_TYPES,
  FormSteps,
  TheoryItemFormComponent,
} from '../../ui/theory-item-form/theory-item-form.component';
import { RecalculationConfirmComponent } from '../../ui/recalculation-confirm/recalculation-confirm.component';
import { QuestionWorkspaceComponent } from '../../ui/question-workspace/question-workspace.component';
import { questionTypeChoicesOf } from '../../ui/question-type-picker/question-type-choices';
import { StatementViewComponent } from '../../ui/statement-view/statement-view.component';
import { injectHeldNavigation } from '../../../data-access/held-navigation';

/** UI preference: the type of the last question the professor created, which a new one starts as. */
export const LAST_TYPE_KEY = 'tpi.pref.challenges.questionEditor.lastType';

/** The type a new question starts as until the professor has created one. */
export const DEFAULT_NEW_TYPE: TheoryItemType = 'MULTIPLE_CHOICE';

/**
 * The type a new question starts as: the last one created, or the default.
 * @returns a type the editor can write
 */
const startingType = (): TheoryItemType => {
  try {
    const saved = localStorage.getItem(LAST_TYPE_KEY);
    return EDITABLE_THEORY_ITEM_TYPES.find(type => type === saved) ?? DEFAULT_NEW_TYPE;
  } catch {
    return DEFAULT_NEW_TYPE;
  }
};

/**
 * Remembers the type of a question just created for the next new one.
 * @param type the type created
 */
const rememberType = (type: TheoryItemType): void => {
  try {
    localStorage.setItem(LAST_TYPE_KEY, type);
  } catch {
    // The preference is a convenience: without storage the default type is used.
  }
};

/**
 * Whether two category choices hold the same categories, in any order.
 * @param a one choice
 * @param b the other
 * @returns true when they are the same set
 */
function sameIds(a: readonly number[], b: readonly number[]): boolean {
  const set = new Set(a);
  return a.length === b.length && b.every(id => set.has(id));
}

/**
 * Question Editor Page component for creating, editing, and logically deleting
 * theoretical questions across the supported types (HU59, Tasks #3021, #3022, #3023; HU70, Task #3472;
 * HU13, Task #4904 for the open answer).
 *
 * The question is written in the same panel as inside a quiz (HU122): the types on the right,
 * the form on the left, one form per type visited so changing the type loses nothing. The page
 * itself holds only what the panel cannot show, the loading and a question that failed to load.
 * Saving goes back to the bank, where a toast confirms it and the question is marked. A new
 * question can start from a copy of another one (`?from=<itemId>`).
 */
@Component({
  selector: 'app-question-editor-page',
  standalone: true,
  imports: [
    RouterLink,
    GenericButton,
    GenericButtonStyle,
    GenericConfirmModal,
    GenericCallout,
    GenericPageLoading,
    GenericTooltip,
    QuestionWorkspaceComponent,
    TheoryItemFormComponent,
    RecalculationConfirmComponent,
    ItemCategoryPickerComponent,
    StatementViewComponent,
    TPipe,
  ],
  templateUrl: './question-editor-page.component.html',
  styleUrl: './question-editor-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  // Ctrl/Cmd + Enter saves from any field of the form, which is inside the panel.
  host: { '(document:keydown)': 'onShortcut($event)' },
})
export class QuestionEditorPageComponent implements OnInit, LeaveConfirmable {
  private readonly i18n = inject(I18nPort);
  private readonly router = inject(Router);
  private readonly bankService = inject(TheoryBankService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly categoryService = inject(ItemCategoryService);
  private readonly toast = inject(ToastService);
  private readonly injector = inject(Injector);

  /**
   * Optional itemId input from route param (e.g. /questions/:itemId/edit).
   */
  readonly itemId = input<string | undefined>();

  /** Query parameter of a new question that starts as a copy of this question of the bank. */
  readonly from = input<string | undefined>();

  /** The question a new one was copied from, which fills the form; null otherwise. */
  readonly sourceItem = signal<TheoryItem | null>(null);

  /** HU111: the course whose bank the question belongs to; the editor goes back there. */
  private readonly cohortId = routeCohortId();

  private readonly course = inject(CohortContextFacade);

  /** HU110: the categories are those of the course of the route (the editor lives under it). */
  private readonly followCategoryCourse = effect(() =>
    this.categoryService.useCourse(this.cohortId()),
  );

  /**
   * HU123: whether this course has AI, which an open answer needs to ask the AI correction. The
   * course guards start reading the course but do not wait for it: the save waits instead.
   */
  private readonly courseAi = computed(() =>
    cohortContextAiPermission(this.cohortId(), this.course),
  );
  readonly courseHasAi = computed(() => this.courseAi() === 'allowed');
  /** Whether the course is still being read; the question is not saved until it is. */
  readonly courseLoading = computed(() => this.courseAi() === 'checking');
  /**
   * Whether the course was read but it is not known if it has AI. The form says so where the AI
   * switch goes: saved now, an open question is corrected by key terms only. It is never blocked, so a
   * professor can always write open questions.
   */
  readonly courseAiUnconfirmed = computed(() =>
    cohortContextAiUnreadable(this.cohortId(), this.course),
  );

  /** Reads the course again, to know whether it has AI. */
  retryCourseAi(): void {
    this.course.reload();
  }

  /** The bank to go back to: the tab of the course. */
  readonly bankLink = computed(() => bankUrl(this.cohortId()));

  // State signals
  readonly isEditMode = computed(() => !!this.itemId());
  readonly isLoading = signal(false);
  readonly isSaving = signal(false);
  readonly isDeleteModalOpen = signal(false);
  readonly isDeleting = signal(false);

  /** HU51: the impact of the edit waiting for the professor's confirmation. */
  readonly impact = signal<ImpactSummary | null>(null);
  readonly isConfirmOpen = signal(false);
  /** HU48/HU51: optional reason typed in the confirmation. */
  readonly reason = signal('');
  /** The edit the confirmation is about; saved as is once confirmed. */
  private pendingEdit: TheoryItemRequest | null = null;

  // Existing item details in edit mode (HU59 #3023)
  readonly activeItem = signal<TheoryItem | null>(null);

  /** The type being written: a new question starts as the last type created and can change it in the panel. */
  readonly selectedType = signal<TheoryItemType | null>(null);

  /**
   * The types that have a form (HU122): every type a new question went through, so coming back
   * to one finds what was written in it; an existing question has only its own.
   */
  readonly visitedTypes = signal<readonly TheoryItemType[]>([]);

  /** One form per type visited; the fields of each type live in the shared form. */
  private readonly forms = viewChildren(TheoryItemFormComponent);

  /** The wrappers of those forms, where the one in sight is the one that is not hidden. */
  private readonly slots = viewChildren<ElementRef<HTMLElement>>('slot');

  /**
   * Counts, per type, the questions saved with "save and create another": a new count makes the
   * page build the form of that type again, blank, since a form only starts from its seed once
   * (its fields are linked to a seed that never changes for a new question). The forms of the
   * other types are not rebuilt, so what was written in them survives.
   */
  readonly formsGeneration = signal<Partial<Record<TheoryItemType, number>>>({});

  /** The forms to render, each with an identity that changes with the generation of its type. */
  readonly formSlots = computed(() =>
    this.visitedTypes().map(type => ({
      type,
      id: type + ':' + (this.formsGeneration()[type] ?? 0),
    })),
  );

  /** The keys that save, as the button says them. */
  readonly shortcutKeys =
    typeof navigator !== 'undefined' && /Mac|iPhone|iPad/.test(navigator.userAgent)
      ? '⌘ Enter'
      : 'Ctrl Enter';

  /** The statement and type-specific fields (HU59 #3021, HU70 #3472) of the type being written. */
  private readonly form = computed(() =>
    this.forms().find(candidate => candidate.type() === this.selectedType()),
  );

  /** The banner shows a problem the form found before sending (not one the backend sent). */
  private readonly localProblemShown = signal(false);

  /** H-02: the banner of a problem found before sending goes as soon as the question is valid again. */
  private readonly clearLocalProblem = effect(() => {
    const form = this.form();
    if (!this.localProblemShown() || !form) return;
    if (form.isComplete() && form.validationError() === null) {
      this.localProblemShown.set(false);
      this.generalError.set(null);
    }
  });

  /** Where the steps of each type's form stand, as each form tells it. */
  private readonly stepsByType = signal<Partial<Record<TheoryItemType, FormSteps>>>({});

  /** The steps of the form in sight; null until it tells them. */
  protected readonly formSteps = computed(() => {
    const type = this.selectedType();
    return type ? (this.stepsByType()[type] ?? null) : null;
  });

  protected recordSteps(type: TheoryItemType, steps: FormSteps): void {
    this.stepsByType.update(all => ({ ...all, [type]: steps }));
  }

  protected nextStep(): void {
    this.form()?.nextStep();
  }

  protected previousStep(): void {
    this.form()?.previousStep();
  }

  /** Where a problem with the question is shown; it takes the focus so it is never missed. */
  private readonly errorBox = viewChild<ElementRef<HTMLElement>>('errorBox');

  /** HU110: the professor's categories to choose from. */
  readonly categories = computed((): readonly ItemCategory[] =>
    this.categoryService.categories.hasValue() ? this.categoryService.categories.value() : [],
  );

  /** HU110: the categories chosen for the question. */
  readonly selectedCategoryIds = signal<number[]>([]);

  /** The categories the question had when it was opened (or last saved). */
  private readonly savedCategoryIds = signal<number[]>([]);

  /** HU110: the chosen categories differ from the saved ones. */
  readonly categoriesChanged = computed(() => {
    const saved = new Set(this.savedCategoryIds());
    const chosen = this.selectedCategoryIds();
    return chosen.length !== saved.size || chosen.some(id => !saved.has(id));
  });

  /** Whether the active form holds edits that were not saved yet; merely opening a question is none. */
  readonly hasUnsavedChanges = computed(
    () => !this.isLoading() && (this.form()?.dirty() === true || this.categoriesChanged()),
  );

  /** Holds the navigation that leaves the page while its confirmation is open. */
  private readonly leave = injectHeldNavigation();

  /** The navigation the guard held back for unsaved edits, or null. */
  readonly pendingNavigation = this.leave.pending;

  // Error feedback state (HU59 #3022)
  readonly fieldErrors = signal<FieldErrors>({});
  readonly generalError = signal<string | null>(null);

  /** The question to edit could not be loaded: there is nothing to write, so the panel stays shut. */
  readonly loadFailed = signal(false);

  /** The rows of the panel of types, the same as in the quiz. */
  readonly typeChoices = computed(() => {
    this.i18n.lang();
    return questionTypeChoicesOf(this.i18n, EDITABLE_THEORY_ITEM_TYPES);
  });

  readonly editorTitle = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.isEditMode() ? 'theoryBankUi.editor.editTitle' : 'theoryBankUi.editor.newTitle',
    );
  });

  /** What the panel says under its title: the version being edited, or where the question goes. */
  readonly editorSubtitle = computed(() => {
    this.i18n.lang();
    const item = this.activeItem();
    if (this.isEditMode()) {
      return item
        ? this.i18n.t('theoryBankUi.editor.editSubtitle', {
            number: item.versionNumber,
            total: item.totalVersions,
          })
        : '';
    }
    return this.i18n.t(
      this.sourceItem() ? 'theoryBankUi.editor.copyOf' : 'theoryBankUi.editor.newSubtitle',
    );
  });

  /** A dialog asks something over the editor: the panel steps aside until it is answered. */
  private readonly dialogOpen = computed(
    () => this.isDeleteModalOpen() || this.isConfirmOpen() || this.pendingNavigation() !== null,
  );

  /**
   * Whether the panel is shown. It closes while the question loads or a dialog is open and comes
   * back as it was, because the forms belong to this page (the quiz composer does the same).
   */
  readonly workspaceOpen = computed(
    () => !this.isLoading() && !this.loadFailed() && !this.dialogOpen(),
  );

  /** At least one question was created since the editor was opened: its exit says "Listo". */
  readonly savedInSession = signal(false);

  /** The question created last in this session, which the bank marks when the professor leaves. */
  readonly lastCreatedId = signal<number | null>(null);

  ngOnInit(): void {
    this.savedInSession.set(false);
    this.lastCreatedId.set(null);
    const id = this.itemId();
    const from = Number(this.from());
    if (id) {
      this.loadItem(Number(id));
    } else if (from) {
      this.loadSource(from);
    } else {
      // A new question starts as the last type created, so the form is there from the start.
      this.openType(startingType());
    }
  }

  /**
   * Fills a new question with a copy of another one: same type, content and categories.
   * The copy is the starting point, so it is not an unsaved change until it is edited.
   * @param id the question to copy
   */
  private loadSource(id: number): void {
    this.isLoading.set(true);
    this.bankService.getItem(id).subscribe({
      next: item => {
        this.sourceItem.set(item);
        this.openType(item.type);
        this.resetCategories((item.categories ?? []).map(category => category.id));
        this.isLoading.set(false);
      },
      error: () => {
        // The panel opens blank, so the way out is said in a toast, not in a callout it would hide.
        this.toast.error(this.i18n.t('theoryBankUi.editor.copyFailed'));
        this.openType(startingType());
        this.isLoading.set(false);
      },
    });
  }

  /**
   * Loads an existing question for versioned editing (#3023).
   */
  loadItem(id: number): void {
    this.isLoading.set(true);
    this.bankService.getItem(id).subscribe({
      next: item => {
        this.activeItem.set(item);
        this.openType(item.type);
        this.resetCategories((item.categories ?? []).map(category => category.id));
        this.isLoading.set(false);
      },
      error: err => {
        this.loadFailed.set(true);
        // Read through `challengeErrorStatus`: in production the auth interceptor wraps the problem in an ApiError.
        const status = challengeErrorStatus(err);
        const key = status === 403 ? 'forbidden' : status === 404 ? 'notAvailable' : 'loadFailed';
        this.generalError.set(
          errorCodeMessage(err, this.i18n) ?? this.i18n.t(`theoryBankUi.editor.${key}`),
        );
        this.isLoading.set(false);
      },
    });
  }

  // --- Save / Submit ---

  /**
   * Saves the question of the type being written. An edit goes back to the bank; a new one
   * stays on the page with a blank form to write the next, until the professor says "Listo".
   */
  saveQuestion(): void {
    // The button is disabled while saving; the shortcut is not, so it asks here.
    if (this.isSaving()) return;
    this.fieldErrors.set({});
    this.generalError.set(null);
    this.localProblemShown.set(false);

    const form = this.form();
    if (!form || this.isDeleting() || this.courseLoading()) return;
    // A question in steps is saved from its last step only, as its buttons are.
    if (!form.onLastStep()) return;
    const validationError = form.validationError();
    if (validationError) {
      this.localProblemShown.set(true);
      this.showError(validationError);
      return;
    }

    const dto = form.buildRequest();
    this.isSaving.set(true);

    const activeId = this.itemId();
    if (activeId && !form.dirty() && this.categoriesChanged()) {
      // HU110 (CA2): only the categories changed, so no new version is created.
      this.saveCategories(Number(activeId), () =>
        this.backToBank(
          this.i18n.t('theoryBankUi.categories.savedNoVersion', {
            number: this.activeItem()?.versionNumber ?? 1,
          }),
        ),
      );
    } else if (activeId) {
      // HU51 (CI-66): before a versioned update (HU59 #3023), see what it would recalculate. An
      // erratum saves right away; a recalculation waits for the professor's confirmation.
      // Tied to the page: leaving while the preview is pending must not save the abandoned edit.
      this.bankService
        .previewImpact(Number(activeId), dto)
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe({
          next: impact => {
            if (this.previewIsStale(dto)) {
              this.isSaving.set(false);
              return;
            }
            if (!needsConfirmation(impact)) {
              this.update(Number(activeId), dto);
              return;
            }
            // N-08: the challenges keep their own copy, so there is nothing to recalculate or
            // confirm. It saves right away and says the quizzes keep their version.
            if (recalculatesNothing(impact)) {
              this.update(Number(activeId), { ...dto, recalculationConfirmed: true }, true);
              return;
            }
            const summary = summarizeImpacts([impact]);
            // Nothing recalculates (no delivery, answer or content is affected): there is nothing to
            // confirm, so it saves with the confirmation the panel would have asked for, with no reason.
            if (!hasAffectedDeliveries(summary)) {
              this.update(Number(activeId), { ...dto, recalculationConfirmed: true });
              return;
            }
            this.pendingEdit = dto;
            this.impact.set(summary);
            this.reason.set('');
            this.isConfirmOpen.set(true);
          },
          error: err => {
            // A late failure of an abandoned save is not shown over the dialog the professor moved to.
            if (this.previewIsStale(dto)) {
              this.isSaving.set(false);
              return;
            }
            this.showSaveError(err);
          },
        });
    } else {
      // Creation (HU59 #3021), only in the bank of a course (HU111): the route exists only there.
      const cohortId = this.cohortId();
      if (!cohortId) {
        this.isSaving.set(false);
        return;
      }
      const categoryIds = this.selectedCategoryIds();
      const request = categoryIds.length ? { ...dto, categoryIds } : dto;
      this.bankService.createItem(request, cohortId).subscribe({
        next: response => {
          this.isSaving.set(false);
          rememberType(dto.type);
          this.categoryService.reload();
          this.toast.success(this.i18n.t('theoryBankUi.created'));
          this.savedInSession.set(true);
          this.lastCreatedId.set(response.itemId);
          this.startNext();
        },
        error: err => this.showSaveError(err),
      });
    }
  }

  /** "Listo": back to the bank, marking the last question created (the guard asks about unsaved edits). */
  done(): void {
    // A late answer of the running save would find the page gone: wait for it.
    if (this.isSaving()) return;
    void this.router.navigate(this.bankLink(), {
      queryParams: { created: this.lastCreatedId() },
    });
  }

  /**
   * Ctrl/Cmd + Enter saves, as the button of the footer does, while the panel is in sight.
   * @param event the key pressed anywhere on the page
   */
  onShortcut(event: KeyboardEvent): void {
    if (event.key !== 'Enter' || !(event.ctrlKey || event.metaKey) || event.repeat) return;
    if (event.defaultPrevented || event.isComposing || !this.workspaceOpen()) return;
    // Enter inside an open menu, listbox or dialog belongs to it, not to the editor.
    const popup = '[role="menu"], [role="listbox"], [role="dialog"], [role="alertdialog"]';
    if (event.target instanceof Element && event.target.closest(popup)) return;
    event.preventDefault();
    // Before the last step of a question in steps, the shortcut goes on as "Next" does.
    const form = this.form();
    if (form && !form.onLastStep()) {
      form.nextStep();
      return;
    }
    this.saveQuestion();
  }

  /**
   * After a new question was saved to write another: a blank form of the same type, the same
   * categories, no leftover error, and the focus on the first field. Discarded drafts of other
   * types are cleared so only the active type stays mounted. The saved form is the new starting
   * point, so the guard has nothing to ask about it.
   */
  private startNext(): void {
    this.sourceItem.set(null);
    this.fieldErrors.set({});
    this.generalError.set(null);
    this.resetCategories(this.selectedCategoryIds());
    const type = this.selectedType();
    this.visitedTypes.set(type ? [type] : []);
    if (type) {
      this.formsGeneration.update(all => ({ ...all, [type]: (all[type] ?? 0) + 1 }));
    }
    afterNextRender(
      () =>
        this.slots()
          .map(slot => slot.nativeElement)
          .find(slot => !slot.hidden)
          ?.querySelector<HTMLElement>('textarea, input:not([type="hidden"])')
          ?.focus(),
      { injector: this.injector },
    );
  }

  /**
   * HU51: whether the impact (or its failure) arrived for an abandoned save. The impact answers for the edit
   * as it was when saving: if the professor changed the question, opened another dialog (the deletion or the
   * leave one) or confirmed a deletion that is still running, the save is dropped. Nothing was written, the
   * newer edit stays in the form, and saving again asks with it.
   * @param dto the edit the impact was asked for
   * @returns true when the save must be dropped
   */
  private previewIsStale(dto: TheoryItemRequest): boolean {
    const changed = JSON.stringify(this.form()?.buildRequest()) !== JSON.stringify(dto);
    return (
      changed || this.isDeleteModalOpen() || this.isDeleting() || this.pendingNavigation() !== null
    );
  }

  /** HU51: the professor confirmed the recalculation; the edit is saved with the confirmation. */
  confirmRecalculation(): void {
    const id = this.itemId();
    const edit = this.pendingEdit;
    this.pendingEdit = null;
    if (!id || !edit) return;
    const reason = this.reason().trim();
    this.isConfirmOpen.set(false);
    this.update(Number(id), {
      ...edit,
      recalculationConfirmed: true,
      ...(reason ? { reason } : {}),
    });
  }

  /** HU51: the professor cancelled (button or Esc): nothing is saved and the form stays as it was. */
  cancelRecalculation(): void {
    this.pendingEdit = null;
    this.isConfirmOpen.set(false);
    this.isSaving.set(false);
  }

  /**
   * Saves a versioned update (HU59 #3023).
   * @param id the question being edited
   * @param dto the edit, with the confirmation when it recalculates (HU51)
   * @param copiesKeepVersion N-08: nothing was recalculated, so the notice says the quizzes keep
   * their version
   */
  private update(id: number, dto: TheoryItemRequest, copiesKeepVersion = false): void {
    this.bankService
      .updateItem(id, dto)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: response => {
          this.activeItem.set(response);
          const saved = this.i18n.t('theoryBankUi.editor.updated', {
            number: response.versionNumber,
          });
          const updated = copiesKeepVersion
            ? `${saved}. ${this.i18n.t('theoryBankUi.editor.copiesKeepVersion')}`
            : saved;
          // HU110: categories chosen along with the edit are saved after the new version.
          if (this.categoriesChanged()) {
            this.saveCategories(id, () => this.backToBank(updated), updated);
          } else {
            this.isSaving.set(false);
            this.backToBank(updated);
          }
        },
        error: err => this.showSaveError(err),
      });
  }

  /**
   * HU110: saves the categories of an existing question. It does not create a version.
   * @param itemId the question
   * @param done what to show once they are saved
   * @param versionSaved the note of the version just saved with them, if any: when only the
   * categories fail, the professor learns that the version did save
   */
  private saveCategories(itemId: number, done: () => void, versionSaved?: string): void {
    const submitted = this.selectedCategoryIds();
    this.categoryService.assign(itemId, submitted).subscribe({
      next: saved => {
        this.isSaving.set(false);
        const savedIds = saved.map(category => category.id);
        this.savedCategoryIds.set(savedIds);
        // A choice the professor changed while saving is kept: it is still pending, not the saved one.
        if (sameIds(this.selectedCategoryIds(), submitted)) {
          this.selectedCategoryIds.set(savedIds);
        }
        this.bankService.reload();
        done();
      },
      error: err => {
        this.isSaving.set(false);
        const parsed = parseBackendError(this.i18n, err);
        // ERR-060: the drawer's own copy explains what to check, never the server wording.
        const reason =
          (isCategoryReadOnly(err) ? this.i18n.t(CATEGORY_READ_ONLY_KEY) : undefined) ??
          parsed.fieldErrors['category_ids'] ??
          parsed.generalError ??
          this.i18n.t('theoryBankUi.categories.assignFailedDetail');
        this.generalError.set(
          versionSaved
            ? this.i18n.t('theoryBankUi.editor.versionSavedCategoriesFailed', {
                saved: versionSaved,
                reason,
              })
            : reason,
        );
      },
    });
  }

  /**
   * Confirms a saved edit and goes back to the bank, where the question is marked. Saved, the
   * professor leaves with nothing to lose, so the guard does not ask.
   * @param message what was saved
   */
  private backToBank(message: string): void {
    this.toast.success(message);
    void this.leave.runUnguarded(() =>
      this.router.navigate(this.bankLink(), { queryParams: { highlight: this.itemId() } }),
    );
  }

  /**
   * A type picked in the panel. It gets its own form the first time, so what was written in the
   * ones before stays. An existing question keeps its type.
   * @param type the type to write
   */
  chooseType(type: TheoryItemType): void {
    if (this.isEditMode()) return;
    this.openType(type);
  }

  /**
   * Makes a type the one being written, with a form of its own.
   * @param type the type to write
   */
  private openType(type: TheoryItemType): void {
    this.selectedType.set(type);
    this.visitedTypes.update(visited => (visited.includes(type) ? visited : [...visited, type]));
  }

  /**
   * What the form of a type starts from: the question being edited, or the copy for the type it
   * has; the others start blank.
   * @param type the type of the form
   * @returns the question to start from, or null for a blank form
   */
  seedFor(type: TheoryItemType): TheoryItem | null {
    const source = this.sourceItem();
    return this.activeItem() ?? (source?.type === type ? source : null);
  }

  /** The panel's close button, Esc, its backdrop or "Cancelar": back to the bank (the guard asks first). */
  close(): void {
    if (this.isSaving()) return;
    // After "Guardar y crear otra", leaving by any way still marks the last question created.
    if (this.savedInSession()) {
      this.done();
      return;
    }
    void this.router.navigate(this.bankLink());
  }

  /**
   * Shows a problem with the question and takes the focus to it.
   * @param message what to fix
   */
  private showError(message: string): void {
    this.generalError.set(message);
    afterNextRender(() => this.errorBox()?.nativeElement.focus(), { injector: this.injector });
  }

  /**
   * Takes a set of categories as the saved one.
   * @param ids the categories of the question
   */
  private resetCategories(ids: number[]): void {
    this.savedCategoryIds.set(ids);
    this.selectedCategoryIds.set(ids);
  }

  /**
   * Shows why a save failed. A 400 marks each field next to its input. A 409
   * is an edit the service refuses as a whole (HU48: an option id reused with
   * another meaning, or teacher review in an immediate content); it names a
   * field the form has no place for (`type`, `payload.option_ids`), so it goes
   * to the general message instead of being silently dropped. HU51 adds two of those: the 409 of an
   * archived course (`course_cohort_id`) and the 428 of a recalculation saved without confirmation
   * (`recalculation_confirmed`), which only happens if the edit changed between the impact and the
   * save; the 428 always means that, so it gets its own message (ERR-058).
   * With the global toast off (HU51), a 400 on a field the form has no input for (`reason`,
   * `recalculation_confirmed`, `course_cohort_id`) also goes to the general message.
   * @param err the failed impact, create or update
   */
  private showSaveError(err: unknown): void {
    this.isSaving.set(false);
    const parsed = parseBackendError(this.i18n, err);
    // Read through `challengeErrorStatus`: in production the auth interceptor wraps the problem in an ApiError.
    const status = challengeErrorStatus(err);
    // ERR-058: a 428 is the one answer that always means the same thing (HU51: the edit changed
    // between the impact and the save, so it lost its confirmation). It gets its own message
    // instead of the parsed parts, which only repeat it less clearly.
    if (status === 428) {
      this.showError(this.i18n.t('theoryBankUi.editor.recalculationLost'));
      return;
    }
    // A 409 is an edit the service refuses as a whole (HU48: an option id reused with another
    // meaning, teacher review in an immediate content, HU51: an archived course). Each conflict
    // arrives as its own `field: key` problem, which `parseBackendError` already turned into
    // dictionary text, so what is shown is that wording and never the server's.
    if (status === 409) {
      const messages = [...Object.values(parsed.fieldErrors), parsed.generalError];
      this.showError(messages.filter(Boolean).join('; '));
      return;
    }
    this.fieldErrors.set(parsed.fieldErrors);
    const general = [parsed.generalError, ...Object.values(parsed.fieldErrors)].filter(Boolean);
    if (general.length > 0) {
      this.showError([...new Set(general)].join('; '));
    }
  }

  // --- Logical deletion (HU59 #3023) ---

  /** Asks before the logical deletion; never while one is already running. */
  openDeleteModal(): void {
    if (this.isDeleting()) return;
    this.isDeleteModalOpen.set(true);
  }

  /** The professor confirmed: the question is retired and the page goes back to the bank. */
  confirmDelete(): void {
    const id = this.itemId();
    if (!id || this.isDeleting()) return;

    this.isDeleting.set(true);
    this.bankService.deleteItem(Number(id)).subscribe({
      next: () => {
        this.isDeleting.set(false);
        this.categoryService.reload();
        // The question is gone: pending edits have nothing left to be saved into.
        void this.leave.runUnguarded(() => this.router.navigate(this.bankLink()));
      },

      error: err => {
        this.isDeleting.set(false);
        const parsed = parseBackendError(this.i18n, err);
        this.generalError.set(
          parsed.generalError ?? this.i18n.t('theoryBankUi.editor.discardFailed'),
        );
      },
    });
  }

  // --- Unsaved changes ---

  /**
   * Asked by the route guard before any navigation leaves the page (the sidebar, the back link,
   * the browser's Back button). With unsaved edits it holds the navigation and asks first.
   * @param targetUrl the URL the router was heading to
   * @returns whether the page can be left right away
   */
  canLeave(targetUrl: string): boolean {
    if (this.leave.isBypassed() || !this.hasUnsavedChanges()) {
      return true;
    }
    // HU51: only one dialog at a time: leaving drops an open impact confirmation (nothing was written).
    if (this.pendingEdit) {
      this.pendingEdit = null;
      this.isConfirmOpen.set(false);
      this.isSaving.set(false);
    }
    this.leave.hold(targetUrl);
    return false;
  }

  /** Leaves through the held navigation; the edits are dropped with the page. */
  confirmLeave(): void {
    this.leave.confirm();
  }

  /** Stays on the page with the edits untouched. */
  cancelLeave(): void {
    this.leave.cancel();
  }
}
