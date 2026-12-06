import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericBadge,
  GenericCard,
  GenericDropdown,
  GenericIcon,
  GenericIconButton,
  GenericInput,
  GenericMenuItem,
  GenericProgress,
  GenericSelect,
  GenericSelectOption,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../../core/i18n';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import { HelpHintBesideTitleDirective } from '../../../../../../core/ui/help-hint/help-hint-beside-title.directive';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import { CardErrors, countCardErrors } from '../../data-access/cards/card-validation';
import { TestCardPatch } from '../../data-access/cards/cards.store-slice';
import { MAX_WEIGHT } from '../../data-access/totals/grading-totals';
import {
  METHODS_CARD_TYPE_ID,
  SCORING_MODES,
  TestCard,
  TestCardVisibility,
} from '../../data-access/cards/test-card.model';
import { AUTO_GRADING_HELP_TOPICS } from '../../help-topics';
import {
  countClassMethodsErrors,
  SelectorKind,
  validateClassMethods,
} from '../../data-access/test-tree/class-methods-validation';
import { TestClass, TestTreeStatus } from '../../data-access/test-tree/test-tree.models';
import {
  CardServerErrorField,
  ServerFieldError,
} from '../../data-access/validation/grading-validation.models';
import { serverErrorsText } from '../../data-access/validation/server-error-text';
import { ClassMethodsSelectorComponent } from '../class-methods-selector/class-methods-selector.component';
import { ValidationErrorsComponent } from '../validation-errors/validation-errors.component';
import { VisibilitySelectorComponent } from '../visibility-selector/visibility-selector.component';

/** i18n key (under `autoGrading.cards.errors`) of each local field error. */
const ERROR_KEYS: {
  readonly [Field in keyof CardErrors]-?: Readonly<Record<NonNullable<CardErrors[Field]>, string>>;
} = {
  name: { required: 'nameRequired' },
  id: {
    required: 'idRequired',
    tooLong: 'idTooLong',
    format: 'idFormat',
    trailingDot: 'idTrailingDot',
    duplicate: 'idDuplicate',
    retired: 'idRetired',
  },
  points: {
    required: 'pointsRequired',
    min: 'pointsMin',
    max: 'pointsMax',
    decimals: 'pointsDecimals',
  },
  scoring: { required: 'scoringRequired', invalid: 'scoringInvalid' },
  typeId: { unavailable: 'typeUnavailable' },
};

/**
 * Presentational test card of the auto-grading form (HU-8.3-T5, E4): header with test number and name;
 * single-line closed summary with class, points, mode and visibility; accordion with toggle;
 * groups for identity, scoring and visibility; and the responsive methods grid with live filter.
 * Internal test ID is hidden and stable (not shown in the card).
 */
@Component({
  selector: 'app-test-card',
  standalone: true,
  imports: [
    ClassMethodsSelectorComponent,
    GenericBadge,
    GenericCard,
    GenericDropdown,
    GenericIcon,
    GenericIconButton,
    GenericInput,
    GenericProgress,
    GenericSelect,
    GenericTitle,
    HelpHintBesideTitleDirective,
    HelpHintComponent,
    TPipe,
    ValidationErrorsComponent,
    VisibilitySelectorComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  // The click on the header is a pointer shortcut: the keyboard keeps the chevron button, so the
  // listener lives on the host instead of on a non-focusable div.
  host: { '(click)': 'onHeaderClick($event)' },
  templateUrl: './test-card.component.html',
  styleUrl: './test-card.component.css',
})
export class TestCardComponent {
  private readonly i18n = inject(I18nPort);
  protected readonly help = AUTO_GRADING_HELP_TOPICS;

  readonly card = input.required<TestCard>();
  /** 1-based position of the card in the list. */
  readonly position = input(1);
  readonly total = input(1);
  /** Label of the card type in the selected profile. */
  readonly typeLabel = input('');
  readonly errors = input<CardErrors>({});
  readonly canDuplicate = input(true);
  readonly treeStatus = input<TestTreeStatus>('manual');
  readonly classes = input<readonly TestClass[]>([]);
  /** How the class and methods of this card are named: Java binary names, or Vitest paths and titles. */
  readonly selectorKind = input<SelectorKind>('java');
  /** Sandbox validation errors of this card (HU-8.3-T9). */
  readonly serverErrors = input<readonly ServerFieldError[]>([]);
  readonly allTouched = input(false);
  readonly otherCards = input<readonly TestCard[]>([]);
  readonly usedMethodsByOther = input<ReadonlyMap<string, string>>(new Map());

  private readonly touchedFields = signal<Set<string>>(new Set());
  readonly classNotice = signal('');
  /**
   * Set when a card is opened while its header shows an error badge. The fields of the body are
   * rebuilt on every opening and forget what was touched, so without it the badge would count
   * errors the opened card does not show.
   */
  private readonly errorsRevealed = signal(false);

  /** Whether every field shows its errors, touched or not: after a save attempt or a reveal. */
  readonly showAllErrors = computed(() => this.allTouched() || this.errorsRevealed());

  markTouched(field: string): void {
    this.touchedFields.update(s => new Set(s).add(field));
  }

  isTouched(field: string): boolean {
    return this.showAllErrors() || this.touchedFields().has(field);
  }

  /** Opens or closes the card; opening one with an error badge shows the errors it counted. */
  protected onToggle(): void {
    if (this.card().collapsed && this.errorCount() > 0) {
      this.errorsRevealed.set(true);
    }
    this.toggleCollapsed.emit();
  }

  readonly patch = output<TestCardPatch>();
  readonly duplicate = output<void>();
  readonly remove = output<void>();
  readonly toggleCollapsed = output<void>();
  /** What the student sees of the suite (HU-8.4-T3); the container stores it with `setVisibility`. */
  readonly visibilityChange = output<TestCardVisibility>();

  /**
   * A click anywhere on the header toggles the card. Controls inside it (the chevron button, the
   * actions menu) keep their own behaviour, so they are left out.
   */
  protected onHeaderClick(event: MouseEvent): void {
    const target = event.target as HTMLElement | null;
    if (!target?.closest('.test-card-header')) return;
    if (target.closest('button, a, input, select, textarea, [role="menu"]')) return;
    this.onToggle();
  }

  readonly bodyId = computed(() => `test-card-${this.card().uid}-body`);
  readonly titleId = computed(() => `test-card-${this.card().uid}-title`);

  readonly selectsMethods = computed(() => this.card().typeId === METHODS_CARD_TYPE_ID);

  private readonly classMethodsErrors = computed(() =>
    validateClassMethods(
      this.card(),
      { status: this.treeStatus(), classes: this.classes() },
      this.selectorKind(),
    ),
  );

  /** Fields whose local error hides the Sandbox one: the local error is the one shown. */
  private readonly localErrorFields = computed(() => {
    const errors = this.errors();
    const classMethods = this.classMethodsErrors();
    const fields = new Set<CardServerErrorField>();
    for (const field of ['name', 'id', 'points', 'scoring'] as const) {
      if (errors[field]) {
        fields.add(field);
      }
    }
    if (classMethods.className) {
      fields.add('classes');
    }
    if (classMethods.methods.length > 0) {
      fields.add('methods');
    }
    return fields;
  });

  /** Sandbox errors that are shown: the ones of a field with a local error are left out. */
  private readonly shownServerErrors = computed(() =>
    this.serverErrors().filter(
      error => error.target.kind !== 'card' || !this.localErrorFields().has(error.target.field),
    ),
  );

  /** Sandbox errors of the whole card or of its selection, shown above the fields. */
  readonly cardServerErrors = computed(() =>
    this.shownServerErrors().filter(
      error =>
        error.target.kind === 'card' &&
        (error.target.field === 'card' || error.target.field === 'select'),
    ),
  );

  readonly errorCount = computed(
    () =>
      countCardErrors(this.errors()) +
      countClassMethodsErrors(this.classMethodsErrors()) +
      this.shownServerErrors().length,
  );

  readonly header = computed(() => {
    this.i18n.lang();
    return this.i18n.t('autoGrading.cards.header', {
      i: this.position(),
      n: this.total(),
      name: this.card().name,
    });
  });

  /** Simple name of the chosen class ("FooTest"), or "Sin clase"; the full name is in the field. */
  readonly classNameText = computed(() => {
    this.i18n.lang();
    const className = this.card().className;
    if (className === '') {
      return this.i18n.t('autoGrading.cardUi.noClass');
    }
    const separator = this.selectorKind() === 'vitest' ? '/' : '.';
    return className.slice(className.lastIndexOf(separator) + 1) || className;
  });

  /** Component that holds the chosen class ("api"), when it belongs to a composition component. */
  readonly componentText = computed(
    () =>
      this.classes().find(testClass => testClass.name === this.card().className)?.component ?? '',
  );

  /** What the chosen scoring mode does, said under the select. */
  readonly scoringHint = computed(() => {
    this.i18n.lang();
    const scoring = this.card().scoring;
    return scoring === 'all_or_nothing'
      ? this.i18n.t('autoGrading.cardUi.scoringHintAllOrNothing')
      : scoring === 'proportional'
        ? this.i18n.t('autoGrading.cardUi.scoringHintProportional')
        : '';
  });

  readonly typeText = computed(() => {
    this.i18n.lang();
    return this.errors().typeId
      ? this.i18n.t('autoGrading.cards.typeUnavailable')
      : this.typeLabel();
  });

  /** Largest weight the field accepts: all of the grade. */
  readonly maxWeight = MAX_WEIGHT;

  /** Collapsed summary of the weight, e.g. `Peso 40 %`. */
  readonly pointsText = computed(() => {
    this.i18n.lang();
    const rawPoints = this.card().points;
    if (rawPoints === null) {
      return this.i18n.t('autoGrading.cards.pointsUnset');
    }
    const n = new Intl.NumberFormat(this.i18n.lang(), { maximumFractionDigits: 2 }).format(
      rawPoints,
    );
    return this.i18n.t('autoGrading.cardUi.weight', { n });
  });

  readonly scoringText = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`autoGrading.cards.scoring.${this.card().scoring}`);
  });

  readonly visibilityText = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`grading.visibility.options.${this.card().visibility}`);
  });

  /** Chosen visibility as text for the collapsed header; empty for the default `tests`. */
  readonly visibilitySummary = computed(() => {
    this.i18n.lang();
    const visibility = this.card().visibility;
    return visibility === 'tests' ? '' : this.i18n.t(`grading.visibility.summary.${visibility}`);
  });

  readonly errorCountText = computed(() => {
    this.i18n.lang();
    return this.errorCount() === 1
      ? this.i18n.t('autoGrading.cardUi.errorCountOne')
      : this.i18n.t('autoGrading.cardUi.errorsCount', { n: this.errorCount() });
  });

  readonly nameError = computed(() => {
    const error = this.errors().name;
    if (error === 'required' && !this.isTouched('name')) {
      return '';
    }
    return this.errorText(ERROR_KEYS.name, error) || this.serverText('name');
  });
  readonly pointsError = computed(() => {
    const error = this.errors().points;
    if (error === 'required' && !this.isTouched('points')) {
      return '';
    }
    return this.errorText(ERROR_KEYS.points, error) || this.serverText('points');
  });
  readonly scoringError = computed(() => {
    const error = this.errors().scoring;
    if (error === 'required' && !this.isTouched('scoring')) {
      return '';
    }
    return this.errorText(ERROR_KEYS.scoring, error) || this.serverText('scoring');
  });
  /** Sandbox error texts of the class and methods selector; it shows its local errors first. */
  readonly classServerError = computed(() => this.serverText('classes'));
  readonly methodsServerError = computed(() => this.serverText('methods'));
  readonly visibilityServerError = computed(() => this.serverText('visibility'));

  readonly pointsValue = computed(() => {
    const points = this.card().points;
    return points === null ? '' : String(points);
  });

  readonly scoringOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return SCORING_MODES.map(mode => ({
      value: mode,
      label: this.i18n.t(`autoGrading.cards.scoring.${mode}`),
    }));
  });

  readonly menuItems = computed<GenericMenuItem[]>(() => {
    this.i18n.lang();
    const canDup = this.canDuplicate() && this.total() < 100;
    return [
      {
        id: 'duplicate',
        label: canDup
          ? this.i18n.t('autoGrading.cards.actions.duplicate')
          : this.i18n.t('autoGrading.cardUi.actionDuplicateMax'),
        disabled: !canDup,
      },
      { id: 'remove', label: this.i18n.t('autoGrading.cards.actions.remove'), danger: true },
    ];
  });

  onNameChange(name: string): void {
    this.markTouched('name');
    this.patch.emit({ name });
  }

  onClassChange(className: string): void {
    this.markTouched('className');
    const hadMethods = this.card().methods.length > 0;
    if (this.treeStatus() === 'tree' && hadMethods) {
      this.patch.emit({ className, methods: [] });
      this.classNotice.set(this.i18n.t('autoGrading.cardUi.classChangedNotice'));
    } else {
      this.patch.emit({ className });
      this.classNotice.set('');
    }
  }

  /**
   * Emits the typed points: empty is `null`; decimals are kept so validation can reject them.
   * @param value raw text of the points field
   */
  onPointsChange(value: string): void {
    this.markTouched('points');
    const points = value.trim() === '' ? null : Number(value);
    this.patch.emit({ points: points === null || Number.isNaN(points) ? null : points });
  }

  /**
   * Emits the chosen scoring mode.
   * @param value selected option value
   */
  onScoringChange(value: string): void {
    this.markTouched('scoring');
    const scoring = SCORING_MODES.find(mode => mode === value);
    if (scoring) {
      this.patch.emit({ scoring });
    }
  }

  /**
   * Runs the action picked in the card menu.
   * @param item picked menu item
   */
  onMenuSelect(item: GenericMenuItem): void {
    if (item.id === 'duplicate') {
      this.duplicate.emit();
    } else if (item.id === 'remove') {
      this.remove.emit();
    }
  }

  private errorText<Code extends string>(
    keys: Readonly<Record<Code, string>>,
    code?: Code,
  ): string {
    this.i18n.lang();
    return code ? this.i18n.t(`autoGrading.cards.errors.${keys[code]}`) : '';
  }

  private serverText(field: CardServerErrorField): string {
    this.i18n.lang();
    return serverErrorsText(
      this.i18n,
      this.serverErrors().filter(
        error => error.target.kind === 'card' && error.target.field === field,
      ),
    );
  }
}
