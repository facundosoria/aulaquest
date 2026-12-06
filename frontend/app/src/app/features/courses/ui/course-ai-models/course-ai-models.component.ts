import { CdkDrag, CdkDragDrop, CdkDropList, moveItemInArray } from '@angular/cdk/drag-drop';
import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  Injector,
  input,
  linkedSignal,
  output,
  signal,
  TemplateRef,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericSkeleton,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import {
  CourseAssignment,
  CourseDeployment,
  FunctionSpec,
  FUNCTIONS,
  LlmFunction,
  PersonalKeyActivation,
  PersonalKeyUse,
} from '../../../admin/slices/10-llm-models/data-access/function-models.models';
import { CourseAiFunction } from '../../data-access/personal-key-row.models';
import { EvaluatorSlot } from '../../../admin/slices/10-llm-models/data-access/evaluator-slots';
import { FUNCTION_OF_USE } from '../../../admin/slices/10-llm-models/data-access/personal-key-uses';
import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../core/utils/persisted-view-mode.util';
import {
  CourseFunctionState,
  CourseStatusNote,
  CourseStatusTone,
  LlmFunctionCardComponent,
} from '../../../admin/slices/10-llm-models/ui/llm-function-card/llm-function-card.component';

const VIEW_KEY = 'tpi.view.courses.aiModels';
const ORDER_KEY = 'tpi.order.courses.aiModels';

function savedView(): ViewMode {
  return readPersistedViewMode(VIEW_KEY);
}

function savedOrder(): readonly string[] {
  try {
    const raw: unknown = JSON.parse(localStorage.getItem(ORDER_KEY) ?? '[]');
    return Array.isArray(raw) ? raw.filter((id): id is string => typeof id === 'string') : [];
  } catch {
    return [];
  }
}

/** The personal-key use each function runs: every card carries the controls of one. */
const PERSONAL_USE_OF = Object.fromEntries(
  Object.entries(FUNCTION_OF_USE).map(([use, fn]) => [fn, use]),
) as Readonly<Partial<Record<LlmFunction, PersonalKeyUse>>>;

/** Functions a course may not have: the platform only assigns them when it runs them there. */
const OPTIONAL_FUNCTIONS: readonly LlmFunction[] = [
  'PRACTICAL_GRADER',
  'AUTHORING',
  'OPEN_ANSWER_GRADER',
  'AGENT',
  'CODE_AGENT',
];

/** One function of the course with how it stands, ready for its read-only card. */
export interface CourseModelCard {
  readonly spec: FunctionSpec;
  readonly state: CourseFunctionState;
}

/** How a function stands in the course today, already worded, for its card. */
export interface CourseFunctionStatus {
  readonly function: string;
  readonly status: string;
  readonly statusTone: CourseStatusTone;
  readonly change: string;
  readonly notes: readonly CourseStatusNote[];
}

/**
 * "Modelos del curso" for a teacher: the same function cards as the platform screen, read only.
 * Since 2026-10-21 only an ADMIN changes them; a teacher's personal key may answer any function
 * (for the whole course, or only their own requests for the generator), and the card says so.
 */
@Component({
  selector: 'app-course-ai-models',
  imports: [
    CdkDrag,
    CdkDropList,
    GenericButton,
    GenericCallout,
    GenericSkeleton,
    GenericViewToggle,
    HelpHintComponent,
    LlmFunctionCardComponent,
    TPipe,
  ],
  templateUrl: './course-ai-models.component.html',
  styleUrl: './course-ai-models.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseAiModelsComponent {
  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  readonly assignments = input.required<readonly CourseAssignment[]>();
  readonly aiFunctions = input<readonly CourseAiFunction[]>([]);
  readonly deployments = input<readonly CourseDeployment[]>([]);
  /** The personal keys turned on in the course (the teacher's own, or whoever runs the tutor). */
  readonly activations = input<readonly PersonalKeyActivation[]>([]);
  /** Extra drawer content per function: the personal key controls of the tutor and the generator. */
  readonly drawerExtras = input<Partial<Record<LlmFunction, TemplateRef<unknown>>>>({});
  /** The three evaluator places, shown read only in the Evaluator drawer; null shows none. */
  readonly evaluatorPlaces = input<readonly EvaluatorSlot[] | null>(null);
  /** The status of each function in the course; each card shows its own under the model. */
  readonly statuses = input<readonly CourseFunctionStatus[]>([]);
  readonly loading = input(false);
  readonly failed = input(false);
  /** The models behind the cards could not be loaded: the cards stay, without the model name. */
  readonly deploymentsFailed = input(false);
  readonly retry = output<void>();

  /** Cards or list, kept in this browser like the platform screen. */
  readonly view = signal<ViewMode>(savedView());
  /** The functions in the order the person left them, kept in this browser. */
  private readonly order = linkedSignal<readonly string[]>(() => savedOrder());

  readonly cards = computed<CourseModelCard[]>(() => {
    this.i18n.lang();
    // The same functions as the ADMIN screen; Embeddings is infrastructure, not a choice to show.
    const cards = FUNCTIONS.filter(spec => spec.key !== 'EMBEDDING' && this.shown(spec.key)).map(
      spec => ({ spec, state: this.withStatus(spec.key, this.stateOf(spec.key)) }),
    );
    // What has no saved place yet keeps its default one, after the ones that have.
    const order = this.order();
    const rank = (card: CourseModelCard): number => {
      const index = order.indexOf(card.spec.key);
      return index < 0 ? Number.MAX_SAFE_INTEGER : index;
    };
    return cards.sort((a, b) => rank(a) - rank(b));
  });

  /** @param mode cards or list */
  setView(mode: ViewMode): void {
    this.view.set(mode);
    persistViewMode(VIEW_KEY, mode);
  }

  /** @param event a card dropped in its new place */
  drop(event: CdkDragDrop<unknown>): void {
    this.reorder(event.previousIndex, event.currentIndex);
  }

  /**
   * Keyboard alternative to dragging: the handle of a card moves it one place and keeps the focus.
   *
   * @param index the place of the card now
   * @param offset -1 to move it earlier, 1 later
   */
  moveCard(index: number, offset: -1 | 1): void {
    const key = this.cards()[index]?.spec.key;
    if (!key) {
      return;
    }
    this.reorder(index, index + offset);
    afterNextRender(
      () =>
        this.host.nativeElement
          .querySelector<HTMLElement>(`[data-item="${key}"] .card-handle`)
          ?.focus(),
      { injector: this.injector },
    );
  }

  private reorder(from: number, to: number): void {
    const ids: string[] = this.cards().map(card => card.spec.key);
    if (from === to || to < 0 || to >= ids.length) {
      return;
    }
    moveItemInArray(ids, from, to);
    // Cards that are hidden right now keep the place they had, after the visible ones.
    const next = [...ids, ...this.order().filter(id => !ids.includes(id))];
    this.order.set(next);
    try {
      localStorage.setItem(ORDER_KEY, JSON.stringify(next));
    } catch {
      // The order is only a convenience: without storage it lasts until the page is reloaded.
    }
  }

  /**
   * The optional functions only show when the course has an assignment for them, as for ADMIN,
   * or when the administration scheduled a change for them: the card is the only place that says it.
   */
  private shown(fn: LlmFunction): boolean {
    // The practical grader is always offered: a professor can bring a key with no assignment.
    if (fn === 'PRACTICAL_GRADER' || !OPTIONAL_FUNCTIONS.includes(fn)) {
      return true;
    }
    return (
      this.assignments().some(item => item.function === fn) ||
      this.statuses().some(item => item.function === fn && !!item.change)
    );
  }

  private withStatus(fn: LlmFunction, state: CourseFunctionState): CourseFunctionState {
    const status = this.statuses().find(item => item.function === fn);
    return status
      ? {
          ...state,
          status: status.status,
          statusTone: status.statusTone,
          change: status.change,
          notes: status.notes,
        }
      : state;
  }

  private stateOf(fn: LlmFunction): CourseFunctionState {
    const policy = this.aiFunctions().find(item => item.function === fn);
    const personal = this.personalKeyOf(fn);
    if (
      policy?.effectiveMode === 'OFF' ||
      (policy?.effectiveMode === 'TEACHER_KEY_ONLY' && !personal)
    ) {
      return {
        source: 'GLOBAL',
        pending: false,
        currentLabel: '',
        currentProvider: null,
        currentModel: this.i18n.t(
          policy.effectiveMode === 'OFF'
            ? 'courses.aiPolicy.status.off'
            : 'courses.aiPolicy.status.requiresKey',
        ),
        policyLabel: this.i18n.t(
          policy.effectiveMode === 'OFF'
            ? 'courses.aiPolicy.status.off'
            : 'courses.aiPolicy.status.requiresKey',
        ),
      };
    }
    const assignment = this.assignments().find(item => item.function === fn);
    const pending = assignment?.activationState === 'PENDING_CALIBRATION';
    if (personal) {
      return {
        source: 'COURSE',
        pending,
        currentModel:
          personal.model?.modelId ?? this.i18n.t('courses.aiSettings.functions.personalTutor'),
        currentProvider: personal.model?.credentialName ?? null,
        currentLabel: personal.model
          ? `${personal.model.credentialName} · ${personal.model.modelId}`
          : '',
        keyOwner: personal.mine ? 'mine' : 'other',
        assignedLabel: this.i18n.t(
          personal.mine
            ? 'courses.aiSettings.functions.personalMine'
            : 'courses.aiSettings.functions.personalOther',
        ),
      };
    }
    const deployment = this.deployments().find(
      item => item.id === assignment?.principalModelDeploymentId,
    );
    const provider = deployment ? (deployment.credentialName ?? deployment.provider) : null;
    return {
      source: assignment?.source ?? 'GLOBAL',
      pending,
      // The Code agent with no model at all is disabled: the card says so instead of "organization".
      currentModel:
        deployment?.modelId ??
        ((fn === 'CODE_AGENT' || fn === 'AGENT') && !assignment?.principalModelDeploymentId
          ? null
          : this.i18n.t('courses.aiSettings.functions.unknownModel')),
      currentProvider: provider,
      currentLabel: deployment && provider ? `${provider} · ${deployment.modelId}` : '',
      // A read-only card shows only this line under the model, with no dangling separator.
      assignedLabel: this.i18n.t('courses.aiSettings.functions.setByAdmin'),
    };
  }

  /** The personal key that answers a function in this course, if there is one. */
  private personalKeyOf(fn: LlmFunction): PersonalKeyActivation | null {
    const use = PERSONAL_USE_OF[fn];
    if (!use) {
      return null;
    }
    // Every use is one per course except the generator: another teacher's one only answers that
    // teacher's requests, so it is not shown.
    return (
      this.activations().find(
        item =>
          item.function === use && item.status === 'ACTIVE' && (use !== 'generator' || item.mine),
      ) ?? null
    );
  }
}
