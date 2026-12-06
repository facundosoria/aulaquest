import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  output,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericInput,
  GenericModal,
  GenericSegmented,
  GenericTooltip,
  type GenericSegmentedOption,
  type Tone,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../core/i18n';

import {
  ComponentAddDiagnostic,
  ComponentAddField,
  ComponentAddIntent,
  ComponentAddTechnology,
  ComponentFunction,
  DISPLAY_NAME_MAX_LENGTH,
  ExistingComponentRef,
  countHttpServices,
  displayNameError,
  isValidComponentName,
  normalizeDisplayName,
  isValidRootPath,
  normalizeRootPath,
  rootsOverlap,
  suggestComponentName,
  suggestRootPath,
} from '../../data-access/component-add.models';
import { ComponentAddStore } from '../../data-access/component-add.store';
import { WebStackOption } from '../../data-access/technology-selection.models';
import { TechnologyIconComponent } from '../technology-icon/technology-icon.component';
import { WebStackChipsComponent } from '../web-stack-chips/web-stack-chips.component';

const FUNCTIONS: readonly ComponentFunction[] = ['BACKEND', 'FRONTEND'];

/** i18n error key of each rejection code the owner of the composition reports; others are generic. */
const DIAGNOSTIC_KEY: Readonly<Record<string, string>> = {
  COMPONENT_ID_CONFLICT: 'nameTaken',
  ROOT_PATH_CONFLICT: 'rootTaken',
  FUNCTION_UNSUPPORTED: 'functionUnsupported',
  DISPLAY_NAME_INVALID: 'displayNameInvalid',
};

const ERROR_PREFIX = 'practicalAuthoringV2.componentAdd.errors.';
const KEY_PREFIX = 'practicalAuthoringV2.componentAdd.';

/** Label of each field a local error can be about, in the order the dialog reads them. */
const FIELD_LABEL_KEYS: readonly (readonly [ComponentAddField, string])[] = [
  ['function', `${KEY_PREFIX}function.label`],
  ['technology', `${KEY_PREFIX}technology.label`],
  ['name', `${KEY_PREFIX}name.label`],
  ['rootPath', `${KEY_PREFIX}rootPath.label`],
  ['displayName', `${KEY_PREFIX}displayName.label`],
];

interface NameSource {
  readonly open: boolean;
  readonly id: string | null;
  readonly fn: ComponentFunction | null;
  readonly existing: readonly ExistingComponentRef[];
}

interface RootSource {
  readonly open: boolean;
  readonly fn: ComponentFunction | null;
  readonly existing: readonly ExistingComponentRef[];
}

interface StackSource {
  readonly open: boolean;
  readonly fn: ComponentFunction | null;
  readonly technologyId: string | null;
  readonly stacks: readonly WebStackOption[];
  readonly limited: boolean;
}

/** One technology of the chosen function, drawn as a row of the list. */
interface TechnologyRow {
  readonly id: string;
  readonly name: string;
  readonly picked: boolean;
  /** Why the row cannot be picked; null when it can. */
  readonly reason: string | null;
  readonly kindLabel: string;
  readonly kindTone: Tone;
  /** Accessible name of the radio. */
  readonly ariaLabel: string;
}

/** Which of the two typed fields the author has edited, so its error shows while typing. */
interface Touched {
  readonly name: boolean;
  readonly rootPath: boolean;
  readonly displayName: boolean;
}

/**
 * "Agregar componente": asks which function (backend or frontend) and which technology a new
 * component has, plus its id and root folder. It only emits that intent; nothing about files,
 * templates or runtimes is decided here. The technologies come from the capability model and the
 * conflicts found by the owner of the composition arrive as `diagnostics`. Cancelling emits
 * `closed` and nothing else, so no draft changes.
 *
 * Only what the backend publishes can be picked: a technology it cannot create stays in the list
 * but disabled, with its reason in text; the stacks offered for a backend are the available ones of
 * its technology, drawn inside that technology's row, and none is offered once the composition
 * holds the most HTTP services it allows. «Agregar» is enabled only with every value valid.
 *
 * A backend component also picks its web stack: the stack already names the language and the
 * persistence, so it replaces a second persistence control instead of duplicating it. The example
 * endpoints are authoring only and never reach the composition document.
 */
@Component({
  selector: 'app-component-add-dialog',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericInput,
    GenericModal,
    GenericSegmented,
    GenericTooltip,
    OverlayFocusDirective,
    TPipe,
    TechnologyIconComponent,
    WebStackChipsComponent,
  ],
  template: `
    <generic-modal
      size="md"
      [open]="open()"
      [dismissable]="!busy()"
      [title]="'practicalAuthoringV2.componentAdd.title' | t"
      [closeLabel]="'common.actions.close' | t"
      (closed)="closed.emit()"
    >
      <div class="dialog">
        <p class="description">{{ 'practicalAuthoringV2.componentAdd.description' | t }}</p>
        @if (unavailable()) {
          <generic-callout tone="warning" density="compact">
            <p>{{ unavailableText() }}</p>
          </generic-callout>
        }
        <p class="summary">{{ summaryText() }}</p>
        <div class="function">
          <span class="label">
            {{ 'practicalAuthoringV2.componentAdd.function.label' | t }}
          </span>
          <generic-segmented
            [label]="'practicalAuthoringV2.componentAdd.function.label' | t"
            [options]="functionOptions()"
            [value]="selectedFunction() ?? ''"
            [disabled]="busy() || unavailable()"
            (valueChange)="chooseFunction($event)"
          />
        </div>
        <fieldset class="technologies" [disabled]="busy() || unavailable()">
          <legend class="label">
            {{ 'practicalAuthoringV2.componentAdd.technology.label' | t }}
          </legend>
          <ul class="rows">
            @for (row of technologyRows(); track row.id) {
              <li class="row" [class.picked]="row.picked" [class.locked]="row.reason !== null">
                <generic-tooltip [text]="row.reason ?? ''" [disabled]="row.reason === null">
                  <label class="pick">
                    <app-technology-icon [technologyId]="row.id" />
                    <!-- ui-kit#355: GenericRadioOption has no row with a brand icon, a kind badge and an inline stack choice yet. -->
                    <input
                      type="radio"
                      name="component-add-technology"
                      [value]="row.id"
                      [checked]="row.picked"
                      [disabled]="row.reason !== null"
                      [attr.aria-label]="row.ariaLabel"
                      (change)="chooseTechnology(row.id)"
                    />
                    <span class="name">{{ row.name }}</span>
                  </label>
                </generic-tooltip>
                <span class="kind">
                  @if (row.reason === null) {
                    <generic-badge [tone]="row.kindTone" appearance="soft" size="sm">
                      {{ row.kindLabel }}
                    </generic-badge>
                  } @else {
                    <span class="blocked">
                      {{ 'practicalAuthoringV2.componentAdd.technology.unavailableShort' | t }}
                    </span>
                  }
                </span>
                <span class="stacks">
                  @if (row.picked) {
                    @if (stackChoices().length > 0) {
                      <app-web-stack-chips
                        [stacks]="stackChoices()"
                        [value]="stackId()"
                        [disabled]="busy() || unavailable()"
                        [label]="
                          'practicalAuthoringV2.componentAdd.stack.label' | t: { name: row.name }
                        "
                        (chosen)="chooseStack($event)"
                      />
                    } @else if (httpLimitReached()) {
                      <span class="limit">{{ limitText() }}</span>
                    }
                  }
                </span>
              </li>
            }
          </ul>
          <p class="feedback" role="status" aria-live="polite">{{ feedbackText() }}</p>
        </fieldset>
        <div class="fields">
          <generic-input
            autocomplete="off"
            [label]="'practicalAuthoringV2.componentAdd.name.label' | t"
            [hint]="'practicalAuthoringV2.componentAdd.name.hint' | t"
            [required]="true"
            [disabled]="busy() || unavailable()"
            [error]="errorText('name')"
            [value]="name()"
            (valueChange)="editName($event)"
          />
          <generic-input
            autocomplete="off"
            [label]="'practicalAuthoringV2.componentAdd.rootPath.label' | t"
            [hint]="'practicalAuthoringV2.componentAdd.rootPath.hint' | t"
            [required]="true"
            [disabled]="busy() || unavailable()"
            [error]="errorText('rootPath')"
            [value]="rootPath()"
            (valueChange)="editRootPath($event)"
          />
          <generic-input
            autocomplete="off"
            [label]="'practicalAuthoringV2.componentAdd.displayName.label' | t"
            [hint]="'practicalAuthoringV2.componentAdd.displayName.hint' | t"
            [maxlength]="displayNameMaxLength"
            [disabled]="busy() || unavailable()"
            [error]="errorText('displayName')"
            [value]="displayName()"
            (valueChange)="editDisplayName($event)"
          />
        </div>
        <generic-checkbox
          [label]="'practicalAuthoringV2.componentAdd.exampleEndpoints.label' | t"
          [description]="'practicalAuthoringV2.componentAdd.exampleEndpoints.hint' | t"
          [disabled]="busy() || unavailable()"
          [checked]="includeExamples()"
          (checkedChange)="toggleExamples($event)"
        />
        @if (generalDiagnostic(); as key) {
          <generic-callout tone="danger" density="compact">
            <p>{{ key | t }}</p>
          </generic-callout>
        }
      </div>
      <div footer class="footer">
        <p class="add-blocked" role="status" data-testid="component-add-blocked">
          {{ addBlockedText() }}
        </p>
        <generic-button variant="ghost" [disabled]="busy()" (click)="closed.emit()">
          {{ 'common.actions.cancel' | t }}
        </generic-button>
        <generic-button variant="primary" [disabled]="!canAdd()" (click)="submit()">
          {{
            (busy()
              ? 'practicalAuthoringV2.componentAdd.adding'
              : 'practicalAuthoringV2.componentAdd.add'
            ) | t
          }}
        </generic-button>
      </div>
    </generic-modal>
  `,
  styleUrl: './component-add-dialog.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ComponentAddDialogComponent {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly i18n = inject(I18nPort);
  private readonly componentAdd = inject(ComponentAddStore);

  readonly open = input(false);
  /** Technologies of the capability model, available or not, in the order to show them. */
  readonly technologies = input<readonly ComponentAddTechnology[]>([]);
  /** Components already in the composition; new ids and roots are suggested around them. */
  readonly existingComponents = input<readonly ExistingComponentRef[]>([]);
  /** Most components the composition may hold, or null when it is not known. */
  readonly maxComponents = input<number | null>(null);
  /**
   * Most HTTP services the composition may hold, or null when the backend does not publish it: the
   * dialog then offers every stack and the backend judges.
   */
  readonly maxHttpServices = input<number | null>(null);
  /** Rejections of the last intent, reported by the owner of the composition. */
  readonly diagnostics = input<readonly ComponentAddDiagnostic[]>([]);
  /** Text of why no component can be added right now; null when one can. */
  readonly unavailableReason = input<string | null>(null);
  /** The intent is being resolved: nothing can be edited, sent or dismissed. */
  readonly busy = input(false);

  /** The author's request, for the owner of the composition to resolve. */
  readonly add = output<ComponentAddIntent>();
  readonly closed = output<void>();
  /** A field changed, so the diagnostics of the previous intent no longer describe it. */
  readonly edited = output<void>();

  constructor() {
    // The capabilities the stack choice reads are asked for when the dialog opens, and a failed
    // read is retried then; a dialog nobody opened pays for nothing.
    effect(() => {
      if (this.open()) this.componentAdd.openStacks();
    });
  }

  /** Functions that have at least one available technology. */
  protected readonly enabledFunctions = computed(() =>
    FUNCTIONS.filter(fn => this.candidates(fn).length > 0),
  );

  protected readonly unavailable = computed(
    () => this.unavailableReason() !== null || this.enabledFunctions().length === 0,
  );

  protected readonly unavailableText = computed(() => {
    this.i18n.lang();
    return (
      this.unavailableReason() ?? this.i18n.t('practicalAuthoringV2.componentAdd.noTechnology')
    );
  });

  protected readonly selectedFunction = linkedSignal<
    { open: boolean; enabled: readonly ComponentFunction[] },
    ComponentFunction | null
  >({
    source: () => ({ open: this.open(), enabled: this.enabledFunctions() }),
    computation: (source, previous) =>
      previous?.value &&
      previous.source.open === source.open &&
      source.enabled.includes(previous.value)
        ? previous.value
        : (source.enabled[0] ?? null),
  });

  protected readonly technologyId = linkedSignal<
    { open: boolean; fn: ComponentFunction | null },
    string | null
  >({
    source: () => ({ open: this.open(), fn: this.selectedFunction() }),
    computation: (source, previous) => {
      const options = source.fn ? this.candidates(source.fn) : [];
      return previous?.value &&
        previous.source.open === source.open &&
        options.some(option => option.id === previous.value)
        ? previous.value
        : (options[0]?.id ?? null);
    },
  });

  /** HTTP services the composition holds, pending components included. */
  private readonly httpServices = computed(() => countHttpServices(this.existingComponents()));

  /**
   * Whether the composition holds as many HTTP services as it may. Without a published limit it is
   * never reached here: the backend rejects what it does not admit.
   */
  protected readonly httpLimitReached = computed(() => {
    const max = this.maxHttpServices();
    return this.selectedFunction() === 'BACKEND' && max !== null && this.httpServices() >= max;
  });

  /** Available web stacks of every technology: the only ones the dialog can ever offer. */
  private readonly availableStacks = computed(() =>
    this.componentAdd.stackOptions().filter(stack => stack.available),
  );

  /**
   * Web stacks offered for the chosen technology: only a backend carries one, only the available
   * stacks of that technology, and none once the composition holds the most HTTP services it
   * allows. The stack already names the language, so there is no second persistence control.
   */
  protected readonly stackChoices = computed<readonly WebStackOption[]>(() => {
    if (this.selectedFunction() !== 'BACKEND' || this.httpLimitReached()) return [];
    const technologyId = this.technologyId();
    return this.availableStacks().filter(stack => stack.technologyId === technologyId);
  });

  /**
   * The chosen stack, or null for none. It survives only while the chosen technology still offers
   * it, the same rule the creation flow applies: choosing another language, or reaching the HTTP
   * services limit, drops it instead of hiding it, so a stack the author did not pick again is
   * never sent.
   */
  protected readonly stackId = linkedSignal<StackSource, string | null>({
    source: () => ({
      open: this.open(),
      fn: this.selectedFunction(),
      technologyId: this.technologyId(),
      stacks: this.availableStacks(),
      limited: this.httpLimitReached(),
    }),
    computation: (source, previous) => {
      const usable = (id: string | null): boolean =>
        id !== null &&
        source.fn === 'BACKEND' &&
        !source.limited &&
        source.stacks.some(stack => stack.id === id && stack.technologyId === source.technologyId);
      return previous?.source.open === source.open && usable(previous.value)
        ? previous.value
        : null;
    },
  });

  /** Whether the component also asks for the example endpoints the template stages; off by default. */
  protected readonly includeExamples = linkedSignal<boolean, boolean>({
    source: this.open,
    computation: () => false,
  });

  /**
   * The components as values: a reload that delivers equivalent components (new array, same ids and
   * roots) is not a change, so it must not make the suggestions below recompute.
   */
  private readonly existingByValue = computed(() => this.existingComponents(), {
    equal: (a, b) =>
      a.length === b.length &&
      a.every((item, i) => item.id === b[i].id && item.rootPath === b[i].rootPath),
  });

  /**
   * Starts as a suggestion and follows it while the author has not typed. Once the author edits the
   * field it keeps the typed value until the dialog reopens or the function or technology changes.
   */
  protected readonly name = linkedSignal<NameSource, string>({
    source: () => ({
      open: this.open(),
      id: this.technologyId(),
      fn: this.selectedFunction(),
      existing: this.existingByValue(),
    }),
    computation: (source, previous) => {
      const suggest = (s: NameSource): string =>
        s.id && s.fn ? suggestComponentName(s.id, s.fn, s.existing) : '';
      const sameContext =
        previous?.source.open === source.open &&
        previous.source.id === source.id &&
        previous.source.fn === source.fn;
      return sameContext && previous.value !== suggest(previous.source)
        ? previous.value
        : suggest(source);
    },
  });

  /** Optional readable name the student sees; empty on every opening and never suggested. */
  protected readonly displayName = linkedSignal<boolean, string>({
    source: this.open,
    computation: () => '',
  });

  protected readonly displayNameMaxLength = DISPLAY_NAME_MAX_LENGTH;

  protected readonly rootPath = linkedSignal<RootSource, string>({
    source: () => ({
      open: this.open(),
      fn: this.selectedFunction(),
      existing: this.existingByValue(),
    }),
    computation: (source, previous) => {
      const suggest = (s: RootSource): string => (s.fn ? suggestRootPath(s.fn, s.existing) : '');
      const sameContext = previous?.source.open === source.open && previous.source.fn === source.fn;
      return sameContext && previous.value !== suggest(previous.source)
        ? previous.value
        : suggest(source);
    },
  });

  /** Local errors of a field show as soon as the author edits it, and all of them once he tries. */
  private readonly attempted = linkedSignal<boolean, boolean>({
    source: this.open,
    computation: () => false,
  });

  private readonly touched = linkedSignal<boolean, Touched>({
    source: this.open,
    computation: () => ({ name: false, rootPath: false, displayName: false }),
  });

  protected readonly functionOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return FUNCTIONS.map(fn => ({
      value: fn,
      label: this.i18n.t(`${KEY_PREFIX}function.${fn}`),
      disabled: !this.enabledFunctions().includes(fn),
    }));
  });

  private readonly forFunction = computed(() => {
    const fn = this.selectedFunction();
    return fn ? this.technologies().filter(tech => tech.functions.includes(fn)) : [];
  });

  /** The technologies of the chosen function as rows; one that cannot be created keeps its reason. */
  protected readonly technologyRows = computed<readonly TechnologyRow[]>(() => {
    this.i18n.lang();
    const picked = this.technologyId();
    return this.forFunction().map(tech => {
      const reason = tech.available
        ? null
        : (tech.reason ?? this.i18n.t(`${KEY_PREFIX}technology.noReason`));
      const both = tech.functions.length > 1;
      const single = tech.functions[0];
      return {
        id: tech.id,
        name: tech.name,
        picked: tech.available && tech.id === picked,
        reason,
        kindLabel: both
          ? this.i18n.t(`${KEY_PREFIX}kind.both`)
          : this.i18n.t(`${KEY_PREFIX}function.${single}`),
        kindTone: both ? 'neutral' : single === 'BACKEND' ? 'danger' : 'primary',
        ariaLabel: tech.available
          ? tech.name
          : this.i18n.t(`${KEY_PREFIX}technology.unavailable`, { name: tech.name }),
      };
    });
  });

  /** Why each unavailable technology of the chosen function cannot be picked, said politely. */
  protected readonly feedbackText = computed(() => {
    this.i18n.lang();
    const reasons = this.forFunction()
      .filter(tech => !tech.available)
      .map(tech =>
        this.i18n.t(`${KEY_PREFIX}technology.reason`, {
          name: tech.name,
          reason: tech.reason ?? this.i18n.t(`${KEY_PREFIX}technology.noReason`),
        }),
      );
    const blockedFunctions = FUNCTIONS.filter(fn => !this.enabledFunctions().includes(fn)).map(fn =>
      this.i18n.t(`${KEY_PREFIX}function.noneNamed`, {
        name: this.i18n.t(`${KEY_PREFIX}function.${fn}`),
      }),
    );
    return [...blockedFunctions, ...reasons].join(' ');
  });

  protected readonly limitText = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`${KEY_PREFIX}stack.limit`, { max: this.maxHttpServices() ?? 0 });
  });

  /** One line about the components the composition already holds, with its limit when known. */
  protected readonly summaryText = computed(() => {
    this.i18n.lang();
    const count = this.existingComponents().length;
    const max = this.maxComponents();
    return max === null
      ? this.i18n.t(`${KEY_PREFIX}existing.noMax`, { count })
      : this.i18n.t(`${KEY_PREFIX}existing.withMax`, { count, max });
  });

  private readonly localErrors = computed<Partial<Record<ComponentAddField, string>>>(() => {
    const errors: Partial<Record<ComponentAddField, string>> = {};
    const existing = this.existingComponents();
    const name = this.name().trim();
    const root = this.rootPath();
    if (!this.technologyId()) errors.technology = 'required';
    if (name.length === 0) errors.name = 'required';
    else if (!isValidComponentName(name)) errors.name = 'invalidName';
    else if (existing.some(component => component.id === name)) errors.name = 'nameTaken';
    const displayNameIssue = displayNameError(this.displayName());
    if (displayNameIssue) errors.displayName = displayNameIssue;
    if (normalizeRootPath(root).length === 0) errors.rootPath = 'required';
    else if (!isValidRootPath(root)) errors.rootPath = 'invalidRoot';
    else if (existing.some(component => rootsOverlap(component.rootPath, root))) {
      errors.rootPath = 'rootTaken';
    }
    return errors;
  });

  /** «Agregar» is enabled only when every value is valid and nothing is being resolved. */
  protected readonly canAdd = computed(
    () =>
      !this.busy() &&
      !this.unavailable() &&
      this.selectedFunction() !== null &&
      Object.keys(this.localErrors()).length === 0,
  );

  /**
   * Why «Agregar» is disabled, in words: the first field that still needs a value, read in the
   * dialog's order. A disabled button is never the only signal, even for a field nobody touched.
   * Empty while it can add, while busy, and while the capability callout already says why.
   */
  protected readonly addBlockedText = computed(() => {
    this.i18n.lang();
    if (this.busy() || this.unavailable() || this.canAdd()) return '';
    const errors = this.localErrors();
    const first = FIELD_LABEL_KEYS.find(([field]) => errors[field]);
    if (!first) return '';
    const [field, labelKey] = first;
    return this.i18n.t(`${KEY_PREFIX}addBlocked`, {
      field: this.i18n.t(labelKey),
      error: this.i18n.t(`${ERROR_PREFIX}${errors[field]}`),
    });
  });

  /** A rejection that is about no field in particular is said in one callout. */
  protected readonly generalDiagnostic = computed(() => {
    const general = this.diagnostics().find(item => item.field === null);
    return general ? `${ERROR_PREFIX}${DIAGNOSTIC_KEY[general.code] ?? 'generic'}` : null;
  });

  protected errorText(field: ComponentAddField): string {
    this.i18n.lang();
    const reported = this.diagnostics().find(item => item.field === field);
    const touched = this.touched();
    const shown =
      this.attempted() ||
      (field === 'name' && touched.name) ||
      (field === 'rootPath' && touched.rootPath) ||
      (field === 'displayName' && touched.displayName);
    const code = reported
      ? (DIAGNOSTIC_KEY[reported.code] ?? 'generic')
      : shown
        ? this.localErrors()[field]
        : undefined;
    return code ? this.i18n.t(`${ERROR_PREFIX}${code}`) : '';
  }

  protected chooseFunction(value: string | undefined): void {
    const fn = FUNCTIONS.find(candidate => candidate === value);
    if (!fn || this.busy() || fn === this.selectedFunction()) return;
    this.selectedFunction.set(fn);
    this.edited.emit();
  }

  protected chooseTechnology(id: string): void {
    if (this.busy()) return;
    if (!this.candidates(this.selectedFunction() ?? 'BACKEND').some(tech => tech.id === id)) return;
    this.technologyId.set(id);
    this.edited.emit();
  }

  protected chooseStack(id: string | null): void {
    if (this.busy()) return;
    if (id !== null && !this.stackChoices().some(option => option.id === id)) return;
    this.stackId.set(id);
    this.edited.emit();
  }

  protected toggleExamples(value: boolean): void {
    if (this.busy()) return;
    this.includeExamples.set(value);
    this.edited.emit();
  }

  protected editName(value: string): void {
    this.name.set(value);
    this.touched.update(state => ({ ...state, name: true }));
    this.edited.emit();
  }

  protected editDisplayName(value: string): void {
    this.displayName.set(value);
    // «Agregar» stays disabled while the name is invalid, so its error shows while typing.
    this.touched.update(state => ({ ...state, displayName: true }));
    this.edited.emit();
  }

  protected editRootPath(value: string): void {
    this.rootPath.set(value);
    this.touched.update(state => ({ ...state, rootPath: true }));
    this.edited.emit();
  }

  protected submit(): void {
    if (!this.canAdd()) return;
    this.attempted.set(true);
    const fn = this.selectedFunction();
    const technologyId = this.technologyId();
    if (!fn || !technologyId || Object.keys(this.localErrors()).length > 0) {
      this.focusInvalidField();
      return;
    }
    const stackId = this.stackId();
    // An empty name is omitted: it never travels as "" nor null.
    const displayName = normalizeDisplayName(this.displayName());
    this.add.emit({
      technologyId,
      function: fn,
      name: this.name().trim(),
      rootPath: normalizeRootPath(this.rootPath()),
      ...(displayName ? { displayName } : {}),
      ...(stackId ? { stackId } : {}),
      ...(this.includeExamples() ? { includeExamples: true } : {}),
    });
  }

  private candidates(fn: ComponentFunction): readonly ComponentAddTechnology[] {
    return this.technologies().filter(tech => tech.available && tech.functions.includes(fn));
  }

  /** The button holds the focus: hand it to the field the message is about. */
  private focusInvalidField(): void {
    afterNextRender(
      () => {
        const root = this.host.nativeElement;
        (
          root.querySelector<HTMLElement>('[aria-invalid="true"]') ??
          root.querySelector<HTMLElement>('input, select')
        )?.focus();
      },
      { injector: this.injector },
    );
  }
}
