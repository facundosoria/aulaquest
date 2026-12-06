import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericCombobox,
  GenericComboboxOption,
  GenericInput,
  GenericSearchField,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../../core/i18n';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import { HelpHintBesideTitleDirective } from '../../../../../../core/ui/help-hint/help-hint-beside-title.directive';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import { METHODS_CARD_TYPE_ID, TestCard } from '../../data-access/cards/test-card.model';
import {
  MethodsError,
  SelectorKind,
  validateClassMethods,
} from '../../data-access/test-tree/class-methods-validation';
import { parseMethodList } from '../../data-access/test-tree/java-names';
import { TestClass, TestTreeStatus } from '../../data-access/test-tree/test-tree.models';
import { joinVitestTestList, parseVitestTestList } from '../../data-access/test-tree/vitest-names';
import { AUTO_GRADING_HELP_TOPICS } from '../../help-topics';

let nextSelectorId = 0;

/**
 * Presentational class and methods picker of one test card (HU-8.3-T6, E4). With a test tree it offers
 * the classes in a searchable combobox and their methods in a responsive column grid with live search,
 * "Marcar todos" and "Ninguno"; without one (manual mode) both are typed.
 * It validates like the Sandbox and emits the new class or method list.
 */
@Component({
  selector: 'app-class-methods-selector',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericCombobox,
    GenericInput,
    GenericSearchField,
    GenericTextarea,
    HelpHintBesideTitleDirective,
    HelpHintComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './class-methods-selector.component.html',
  styleUrl: './class-methods-selector.component.css',
})
export class ClassMethodsSelectorComponent {
  private readonly i18n = inject(I18nPort);
  protected readonly help = AUTO_GRADING_HELP_TOPICS;

  readonly mode = input<'all' | 'class-only' | 'methods-only'>('all');
  /** Shows the "write the names by hand" notice above the class field; a host that says it once for every card turns it off. */
  readonly showManualNotice = input(true);
  readonly treeStatus = input<TestTreeStatus>('manual');
  readonly classes = input<readonly TestClass[]>([]);
  /** How the card names its class and methods: Java binary names, or Vitest file paths and titles. */
  readonly selectorKind = input<SelectorKind>('java');
  /** Whether the card selects specific methods; otherwise it selects the whole class. */
  readonly selectsMethods = input(false);
  readonly className = input('');
  readonly methods = input<readonly string[]>([]);
  /** Sandbox error text of `select.classes` (HU-8.3-T9); a local error is shown instead. */
  readonly classServerError = input('');
  /** Sandbox error text of `select.methods` (HU-8.3-T9); a local error is shown instead. */
  readonly methodsServerError = input('');
  readonly allTouched = input(true);
  readonly otherCards = input<readonly TestCard[]>([]);
  readonly usedMethodsByOther = input<ReadonlyMap<string, string>>(new Map());
  readonly classNotice = input<string>('');

  private readonly touchedFields = signal<Set<string>>(new Set());
  readonly methodQuery = signal('');
  readonly internalNotice = signal('');

  markTouched(field: string): void {
    this.touchedFields.update(s => new Set(s).add(field));
  }

  isTouched(field: string): boolean {
    return this.allTouched() || this.touchedFields().has(field);
  }

  readonly classNameChange = output<string>();
  readonly methodsChange = output<readonly string[]>();
  readonly noticeChange = output<string>();

  readonly methodsErrorId = `class-methods-selector-${nextSelectorId++}-methods-error`;

  readonly effectiveNotice = computed(() => this.internalNotice() || this.classNotice());

  readonly effectiveUsedMethods = computed<ReadonlyMap<string, string>>(() => {
    const explicit = this.usedMethodsByOther();
    if (explicit.size > 0) {
      return explicit;
    }
    const map = new Map<string, string>();
    const currentClass = this.className();
    this.i18n.lang();
    for (const other of this.otherCards()) {
      if (other.className === currentClass) {
        for (const m of other.methods) {
          map.set(m, other.name || this.i18n.t('autoGrading.cardUi.untitled'));
        }
      }
    }
    return map;
  });

  readonly errors = computed(() =>
    validateClassMethods(
      {
        typeId: this.selectsMethods() ? METHODS_CARD_TYPE_ID : 'class',
        className: this.className(),
        methods: this.methods(),
      },
      { status: this.treeStatus(), classes: this.classes() },
      this.selectorKind(),
    ),
  );

  /**
   * Combobox options for the class searchable selector. Each class of a composition component
   * says which one holds it, so the list reads grouped by component.
   */
  readonly comboboxOptions = computed<GenericComboboxOption[]>(() => {
    const options: GenericComboboxOption[] = this.classes().map(testClass => ({
      value: testClass.name,
      label: testClass.name,
      ...(testClass.component !== undefined ? { description: testClass.component } : {}),
    }));
    const current = this.className();
    if (current !== '' && !options.some(option => option.value === current)) {
      options.push({ value: current, label: current });
    }
    return options;
  });

  /** Hint of the class field typed by hand; a component test file is a path, not a class name. */
  readonly classHint = computed(() => {
    this.i18n.lang();
    return this.selectorKind() === 'vitest'
      ? this.i18n.t('autoGrading.testTree.classManualHintVitest')
      : this.i18n.t('autoGrading.testTree.classManualHint');
  });

  /** Methods of the chosen class in the tree. */
  readonly classMethods = computed<readonly string[]>(
    () => this.classes().find(testClass => testClass.name === this.className())?.methods ?? [],
  );

  /**
   * Chosen methods, updated right away on each toggle so quick toggles before the next render do
   * not overwrite each other; it follows the `methods` input whenever that changes.
   */
  readonly chosenMethods = linkedSignal<readonly string[]>(() => this.methods());

  /** Chosen methods the class no longer has; shown checked so they can be unchecked. */
  readonly goneMethods = computed(() =>
    this.chosenMethods().filter(method => !this.classMethods().includes(method)),
  );

  /** Methods visible after applying the local method search query. */
  readonly visibleMethods = computed(() => {
    const all = this.classMethods();
    const q = this.methodQuery().trim().toLowerCase();
    if (!q) {
      return all;
    }
    return all.filter(method => method.toLowerCase().includes(q));
  });

  readonly visibleGoneMethods = computed(() => {
    const gone = this.goneMethods();
    const q = this.methodQuery().trim().toLowerCase();
    if (!q) {
      return gone;
    }
    return gone.filter(method => method.toLowerCase().includes(q));
  });

  readonly chosenCount = computed(
    () => this.classMethods().filter(method => this.chosenMethods().includes(method)).length,
  );

  readonly classError = computed(() => {
    this.i18n.lang();
    const error = this.errors().className;
    if (error === null || (error === 'required' && !this.isTouched('className'))) {
      return '';
    }
    const key = {
      required: 'classRequired',
      invalid: this.selectorKind() === 'vitest' ? 'classInvalidVitest' : 'classInvalid',
      notInTree: 'classNotInTree',
    };
    return this.i18n.t(`autoGrading.testTree.errors.${key[error]}`);
  });

  /** A class with more methods than this gets a search box for them; a short list does not need one. */
  protected readonly methodSearchFrom = 8;

  readonly methodsError = computed(() => {
    this.i18n.lang();
    const methodErrors = this.errors().methods.filter(
      err => err.code !== 'required' || this.isTouched('methods'),
    );
    return methodErrors.map(error => this.methodsErrorText(error)).join(' ');
  });

  /** Error shown under the class control: the local one first, else the Sandbox one. */
  readonly shownClassError = computed(() => this.classError() || this.classServerError());

  /** Error shown under the methods: the local one first, else the Sandbox one. */
  readonly shownMethodsError = computed(() => this.methodsError() || this.methodsServerError());

  /** Hint of the methods field typed by hand: one title per line, or Java names separated by comma. */
  readonly methodsHint = computed(() => {
    this.i18n.lang();
    return this.selectorKind() === 'vitest'
      ? this.i18n.t('autoGrading.testTree.methodsManualHintVitest')
      : this.i18n.t('autoGrading.testTree.methodsManualHint');
  });

  /** Typed method list; keeps what the user wrote while it still parses to the stored methods. */
  readonly methodsText = linkedSignal<readonly string[], string>({
    source: this.methods,
    computation: (methods, previous) =>
      previous && sameList(this.parseMethods(previous.value), methods)
        ? previous.value
        : this.formatMethods(methods),
  });

  /**
   * Emits the chosen class; with a tree, the methods of the previous class no longer apply.
   * If methods were cleared, displays and announces a notice.
   */
  onClassChange(className: string): void {
    if (className === this.className()) {
      return;
    }
    this.markTouched('className');
    const hadMethods = this.methods().length > 0;
    this.classNameChange.emit(className);
    if (this.treeStatus() === 'tree' && hadMethods) {
      this.chosenMethods.set([]);
      this.methodsChange.emit([]);
      const notice = this.i18n.t('autoGrading.cardUi.classChangedNotice');
      this.internalNotice.set(notice);
      this.noticeChange.emit(notice);
    } else {
      this.internalNotice.set('');
      this.noticeChange.emit('');
    }
  }

  /**
   * Emits the methods after toggling one, in tree order; methods outside the tree are kept last.
   */
  onMethodToggle(method: string, checked: boolean): void {
    this.markTouched('methods');
    this.internalNotice.set('');
    this.noticeChange.emit('');
    const chosen = new Set(this.chosenMethods());
    if (checked) {
      chosen.add(method);
    } else {
      chosen.delete(method);
    }
    const inTree = this.classMethods().filter(name => chosen.has(name));
    const outsideTree = [...chosen].filter(name => !this.classMethods().includes(name));
    const next = [...inTree, ...outsideTree];
    this.chosenMethods.set(next);
    this.methodsChange.emit(next);
  }

  /**
   * "Marcar todos" selects all visible methods, omitting those used by another test.
   * If any were omitted, announces the count.
   */
  onSelectAll(): void {
    this.markTouched('methods');
    const visible = this.visibleMethods();
    const usedMap = this.effectiveUsedMethods();
    const free = visible.filter(method => !usedMap.has(method));
    const skipped = visible.length - free.length;

    const nextSet = new Set(this.chosenMethods());
    for (const method of free) {
      nextSet.add(method);
    }
    const inTree = this.classMethods().filter(name => nextSet.has(name));
    const outsideTree = [...nextSet].filter(name => !this.classMethods().includes(name));
    const next = [...inTree, ...outsideTree];
    this.chosenMethods.set(next);
    this.methodsChange.emit(next);

    if (skipped > 0) {
      this.i18n.lang();
      const notice =
        skipped === 1
          ? this.i18n.t('autoGrading.cardUi.methodsSkippedOne')
          : this.i18n.t('autoGrading.cardUi.methodsSkippedMany', { count: skipped });
      this.internalNotice.set(notice);
      this.noticeChange.emit(notice);
    } else {
      this.internalNotice.set('');
      this.noticeChange.emit('');
    }
  }

  /**
   * "Ninguno" deselects all visible methods, including the visible ones the class no longer has.
   */
  onSelectNone(): void {
    this.markTouched('methods');
    const visible = new Set([...this.visibleMethods(), ...this.visibleGoneMethods()]);
    const next = this.chosenMethods().filter(method => !visible.has(method));
    this.chosenMethods.set(next);
    this.methodsChange.emit(next);
    this.internalNotice.set('');
    this.noticeChange.emit('');
  }

  /**
   * Returns whether a method is used by another test and provides its notice string.
   */
  methodUsedDescription(method: string): string {
    const otherName = this.effectiveUsedMethods().get(method);
    if (!otherName) {
      return '';
    }
    this.i18n.lang();
    return this.i18n.t('autoGrading.cardUi.methodUsedBy', { name: otherName });
  }

  /**
   * Keeps the typed text and emits the parsed method list.
   */
  onMethodsTyped(text: string): void {
    this.markTouched('methods');
    this.methodsText.set(text);
    this.methodsChange.emit(this.parseMethods(text));
  }

  /**
   * Splits the text of the methods field with the rules of the language: Java identifiers separated
   * by comma, or the titles of a Vitest file, one per line, which may hold spaces and commas.
   * @param input text of the field
   * @returns the method names in order
   */
  private parseMethods(input: string): readonly string[] {
    return this.selectorKind() === 'vitest'
      ? parseVitestTestList(input).methods
      : parseMethodList(input).methods;
  }

  /** Text of the methods field for a stored list, with the separator of its dialect. */
  private formatMethods(methods: readonly string[]): string {
    return this.selectorKind() === 'vitest' ? joinVitestTestList(methods) : methods.join(', ');
  }

  private methodsErrorText(error: MethodsError): string {
    const key = error.code === 'required' ? 'methodsRequired' : error.code;
    return this.i18n.t(`autoGrading.testTree.errors.${key}`, { name: error.name ?? '' });
  }
}

function sameList(left: readonly string[], right: readonly string[]): boolean {
  return left.length === right.length && left.every((value, index) => value === right[index]);
}
