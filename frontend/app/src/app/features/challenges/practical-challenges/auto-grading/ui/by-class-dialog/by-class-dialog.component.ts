import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  model,
  output,
  untracked,
} from '@angular/core';

import { GenericButton, GenericCheckbox, GenericModal } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { I18nPort } from '../../../../../../core/i18n';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import { AvailableClassInfo } from '../../data-access/cards/class-distribution';
import { MAX_TESTS } from '../../data-access/totals/grading-totals';

/**
 * Dialog "Una por cada clase del repo" (a modal on purpose: it is the short, single-purpose list
 * of the mock; the PR explains the exception to the overlays rule). Lists the test classes (or files) that still have methods
 * no test uses, marks them all, and asks the page to create one test per marked class. The page
 * does the creating, so the whole action can be undone as one step.
 */
@Component({
  selector: 'app-by-class-dialog',
  standalone: true,
  imports: [GenericButton, GenericCheckbox, GenericModal, OverlayFocusDirective, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './by-class-dialog.component.html',
  styleUrl: './by-class-dialog.component.css',
})
export class ByClassDialogComponent {
  private readonly i18n = inject(I18nPort);

  readonly open = model<boolean>(false);

  /** Classes with at least one method no test uses yet. */
  readonly classes = input<readonly AvailableClassInfo[]>([]);

  /** Tests already in the list; the dialog never lets the list go past the maximum. */
  readonly currentCount = input<number>(0);

  /** Singular noun of a test class in the profile ("clase" or "archivo"). */
  readonly classNoun = input<string>('clase');

  /** Plural noun of the test classes ("clases" or "archivos"). */
  readonly classNounPlural = input<string>('clases');

  /** Singular noun of what a class holds ("método" or "test"). */
  readonly methodNoun = input<string>('método');

  /** Plural noun of what a class holds ("métodos" or "tests"). */
  readonly methodNounPlural = input<string>('métodos');

  /** Class names marked to become tests, in list order. */
  readonly created = output<readonly string[]>();

  private readonly marked = linkedSignal<readonly AvailableClassInfo[], ReadonlySet<string>>({
    source: this.classes,
    computation: classes => new Set(classes.map(item => item.className)),
  });

  /** Marked classes in the order the dialog lists them. */
  readonly pickedClasses = computed(() =>
    this.classes()
      .map(item => item.className)
      .filter(name => this.marked().has(name)),
  );

  private submitted = false;

  protected readonly room = computed(() => Math.max(0, MAX_TESTS - this.currentCount()));
  protected readonly count = computed(() => this.pickedClasses().length);
  protected readonly excess = computed(() => Math.max(0, this.count() - this.room()));

  protected readonly canCreate = computed(() => this.count() > 0 && this.excess() === 0);

  protected readonly title = computed(() => {
    this.i18n.lang();
    return this.i18n.t('autoGrading.listTools.byClassDialog.title', { what: this.classNoun() });
  });

  protected readonly confirmLabel = computed(() => {
    this.i18n.lang();
    const count = this.count();
    return count === 0
      ? this.i18n.t('autoGrading.listTools.byClassDialog.okButtonEmpty')
      : this.i18n.t('autoGrading.listTools.byClassDialog.okButton', {
          count,
          testLabel: this.testLabel(count),
        });
  });

  protected readonly summary = computed(() => {
    this.i18n.lang();
    const count = this.count();
    if (this.classes().length === 0) {
      return '';
    }
    if (this.excess() > 0) {
      return this.i18n.t('autoGrading.listTools.byClassDialog.summaryOver', {
        room: this.room(),
        excess: this.excess(),
      });
    }
    if (count === 0) {
      return this.i18n.t('autoGrading.listTools.byClassDialog.summaryMustSelect');
    }
    return count === 1
      ? this.i18n.t('autoGrading.listTools.byClassDialog.summaryWillCreateOne')
      : this.i18n.t('autoGrading.listTools.byClassDialog.summaryWillCreate', {
          count,
          testLabel: this.testLabel(count),
        });
  });

  protected readonly allExistText = computed(() => {
    this.i18n.lang();
    return this.i18n.t('autoGrading.listTools.byClassDialog.allExist', {
      classPlural: this.classNounPlural(),
    });
  });

  protected readonly helpText = computed(() => {
    this.i18n.lang();
    return this.i18n.t('autoGrading.listTools.byClassDialog.help', {
      what: this.classNoun(),
      methodsLabel: this.methodNounPlural(),
    });
  });

  protected readonly groupLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t('autoGrading.listTools.byClassDialog.groupAriaLabel', {
      classPlural: this.classNounPlural(),
    });
  });

  constructor() {
    // Every time the dialog opens it starts with everything marked again and ready to submit.
    effect(() => {
      if (this.open()) {
        untracked(() => {
          this.marked.set(new Set(this.classes().map(item => item.className)));
          this.submitted = false;
        });
      }
    });
  }

  /**
   * Text of the number of methods a class would bring ("1 método", "3 métodos"), with the singular
   * and the plural noun the page passes.
   * @param item class to describe
   * @returns count with its noun
   */
  protected methodsText(item: AvailableClassInfo): string {
    const count = item.freeMethods.length;
    return `${count} ${count === 1 ? this.methodNoun() : this.methodNounPlural()}`;
  }

  protected isMarked(className: string): boolean {
    return this.marked().has(className);
  }

  toggle(className: string): void {
    const next = new Set(this.marked());
    if (!next.delete(className)) {
      next.add(className);
    }
    this.marked.set(next);
  }

  selectAll(): void {
    this.marked.set(new Set(this.classes().map(item => item.className)));
  }

  selectNone(): void {
    this.marked.set(new Set());
  }

  protected onConfirm(): void {
    if (this.submitted || !this.canCreate()) {
      return;
    }
    this.submitted = true;
    this.created.emit(this.pickedClasses());
    this.open.set(false);
  }

  protected onCancel(): void {
    this.open.set(false);
  }

  private testLabel(count: number): string {
    return this.i18n.t(
      count === 1
        ? 'autoGrading.listTools.bulkDialog.testSingular'
        : 'autoGrading.listTools.bulkDialog.testPlural',
    );
  }
}
