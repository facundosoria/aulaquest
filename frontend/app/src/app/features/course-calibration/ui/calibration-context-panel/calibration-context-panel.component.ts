import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { forkJoin, map, Observable, of, Subscription, switchMap, tap } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericEmptyState,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { ToastService } from '../../../../core/services/toast.service';
import { failureAnswer, GoldenSetDetail } from '../../data-access/calibration.models';
import { CourseGoldenSetsService } from '../../data-access/course-calibration-api';
import { CourseEvaluatorSkillsService } from '../../data-access/evaluator-skills-api';
import {
  CASES_COMPONENT,
  ContextEstimate,
  EvaluatorSkill,
  SKILL_COMPONENT_PREFIX,
  skillSelectionKey,
} from '../../data-access/evaluator-skills.models';
import { TokenEstimateComponent } from '../token-estimate/token-estimate.component';

/** Wait after the last change before asking for a new estimate. */
export const ESTIMATE_DEBOUNCE_MS = 400;

/** Where the estimate of the current selection is. */
type EstimateState =
  | { readonly status: 'idle' | 'loading' | 'error' }
  | { readonly status: 'ready'; readonly estimate: ContextEstimate };

/**
 * The evaluator skills of the course and how much context they and the chosen Golden Set take,
 * shown in the start form of the calibration. The course's saved skills are the ones a
 * calibration uses: a changed selection is estimated right away but only counts once saved.
 * A failed estimate never blocks the start; the server checks the context on its own.
 */
@Component({
  selector: 'app-calibration-context-panel',
  imports: [
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericEmptyState,
    GenericSkeleton,
    TokenEstimateComponent,
    TPipe,
  ],
  templateUrl: './calibration-context-panel.component.html',
  styleUrl: './calibration-context-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CalibrationContextPanelComponent {
  private readonly skillsApi = inject(CourseEvaluatorSkillsService);
  private readonly goldenSetsApi = inject(CourseGoldenSetsService);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);
  private readonly destroyRef = inject(DestroyRef);

  readonly courseId = input.required<string>();
  /** The Golden Set chosen in the start form; empty while there is none. */
  readonly goldenSetId = input('');

  readonly skills = this.skillsApi.courseSkillsResource(() => this.courseId());

  readonly sortedSkills = computed(() =>
    [...(this.skills.value() ?? [])].sort((a, b) => a.name.localeCompare(b.name)),
  );
  readonly skillNames = computed<Record<string, string>>(() =>
    Object.fromEntries(this.sortedSkills().map(skill => [skill.skill_key, skill.name])),
  );
  private readonly savedKeys = computed(
    () =>
      new Set(
        (this.skills.value() ?? []).filter(skill => skill.is_active).map(skill => skill.skill_key),
      ),
  );
  /** The skills that are checked, each with the version it would run. */
  private readonly selectedSkills = computed(() =>
    this.sortedSkills().filter(skill => this.selected().has(skill.skill_key)),
  );
  /** What the teacher has checked; it starts as what the course saved. */
  readonly selected = linkedSignal<ReadonlySet<string>>(() => this.savedKeys());
  readonly dirty = computed(
    () => skillSelectionKey(this.selected()) !== skillSelectionKey(this.savedKeys()),
  );

  readonly saving = signal(false);
  readonly saveError = signal<string | null>(null);

  readonly estimateState = signal<EstimateState>({ status: 'idle' });
  readonly estimate = computed(() => {
    const state = this.estimateState();
    return state.status === 'ready' ? state.estimate : null;
  });
  /** Bumped by "Estimate again" to ask once more with the same inputs. */
  private readonly attempt = signal(0);

  /** Texts read once per page: a skill's instruction and a Golden Set's cases do not change. */
  private readonly skillTexts = new Map<string, string>();
  private readonly caseTexts = new Map<string, string>();

  constructor() {
    effect(onCleanup => {
      const courseId = this.courseId();
      const goldenSetId = this.goldenSetId();
      const chosen = this.selectedSkills();
      this.attempt();
      if (!goldenSetId || !this.skills.value()) {
        untracked(() => this.estimateState.set({ status: 'idle' }));
        return;
      }
      untracked(() => this.estimateState.set({ status: 'loading' }));
      let request: Subscription | undefined;
      const timer = setTimeout(() => {
        request = this.estimateOf(courseId, goldenSetId, chosen).subscribe({
          next: estimate => this.estimateState.set({ status: 'ready', estimate }),
          error: () => this.estimateState.set({ status: 'error' }),
        });
      }, ESTIMATE_DEBOUNCE_MS);
      onCleanup(() => {
        clearTimeout(timer);
        request?.unsubscribe();
      });
    });
  }

  /** @param skillKey a skill @param checked whether the course uses it */
  toggle(skillKey: string, checked: boolean): void {
    this.selected.update(current => {
      const next = new Set(current);
      if (checked) {
        next.add(skillKey);
      } else {
        next.delete(skillKey);
      }
      return next;
    });
    this.saveError.set(null);
  }

  /** Back to what the course saved. */
  discard(): void {
    this.selected.set(this.savedKeys());
    this.saveError.set(null);
  }

  save(): void {
    if (this.saving() || !this.dirty()) {
      return;
    }
    this.saving.set(true);
    this.saveError.set(null);
    const byKey = new Map((this.skills.value() ?? []).map(skill => [skill.skill_key, skill]));
    const attached = (this.skills.value() ?? []).filter(
      skill => skill.is_active && this.selected().has(skill.skill_key),
    );
    const chosen = [...this.selected()].flatMap(key => {
      const skill = byKey.get(key);
      return skill && !skill.is_active ? [skill] : [];
    });
    this.skillsApi
      .saveCourseSkills(this.courseId(), [...attached, ...chosen])
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.saving.set(false);
          this.toast.success(this.i18n.t('courses.calibration.context.skills.saved'));
          this.skills.reload();
        },
        error: (failure: unknown) => {
          this.saving.set(false);
          const status = failureAnswer(failure)?.status;
          const gone = status === 404 || status === 409;
          this.saveError.set(
            this.i18n.t(
              gone
                ? 'courses.calibration.context.skills.unknown'
                : 'courses.calibration.errors.generic',
            ),
          );
          if (gone) {
            this.skills.reload();
          }
        },
      });
  }

  retryEstimate(): void {
    this.attempt.update(value => value + 1);
  }

  /**
   * Reads what is not known yet (the Golden Set's cases and each skill's instruction) and asks
   * the server how many tokens it all takes.
   */
  private estimateOf(
    courseId: string,
    goldenSetId: string,
    chosen: readonly EvaluatorSkill[],
  ): Observable<ContextEstimate> {
    const cases = this.cached(this.caseTexts, `${courseId}|${goldenSetId}`, () =>
      this.goldenSetsApi.detail(courseId, goldenSetId).pipe(map(casesText)),
    );
    const skills = chosen.map(skill =>
      this.cached(this.skillTexts, skill.skill_version_id, () =>
        this.skillsApi.content(skill).pipe(map(content => content.system_instruction ?? '')),
      ),
    );
    return forkJoin([cases, ...skills]).pipe(
      switchMap(([casesText, ...skillTexts]) =>
        this.skillsApi.estimate({
          [CASES_COMPONENT]: casesText,
          ...Object.fromEntries(
            chosen.map((skill, i) => [
              `${SKILL_COMPONENT_PREFIX}${skill.skill_key}`,
              skillTexts[i],
            ]),
          ),
        }),
      ),
    );
  }

  private cached(
    store: Map<string, string>,
    key: string,
    read: () => Observable<string>,
  ): Observable<string> {
    const known = store.get(key);
    return known === undefined ? read().pipe(tap(text => store.set(key, text))) : of(known);
  }
}

/**
 * @param detail a Golden Set version with its cases
 * @returns the transcripts as the evaluator reads them, one case after the other
 */
export function casesText(detail: GoldenSetDetail): string {
  return (detail.cases ?? [])
    .map(item =>
      (item.transcript ?? []).map(message => `${message.role}: ${message.content}`).join('\n'),
    )
    .join('\n\n');
}
