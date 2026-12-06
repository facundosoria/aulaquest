import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  untracked,
} from '@angular/core';

import {
  GenericBadge,
  GenericCard,
  GenericConfirmModal,
  GenericIcon,
  GenericInput,
  GenericSelect,
  GenericSelectOption,
  GenericSwitch,
  GenericTabItem,
  GenericTabs,
} from '@2026-p4-fe/ui';

import { PLATFORM_TIME_ZONE } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';
import { COURSES_HELP_TOPICS } from '../../help-topics';
import { CohortStreakSettings } from '../../data-access/course-streaks.models';
import {
  STREAK_FIELDS,
  STREAK_GROUPS,
  StreakNumericField,
  StreakSettingsGroup,
  streakFieldMaximum,
  streakFieldMinimum,
  streakSettingsDraft,
  streakSettingsErrors,
  streakSettingsPayload,
} from '../../data-access/course-streaks.view';
import { timezoneLabel } from '../../data-access/timezone-label';

interface GroupSectionConfig {
  readonly thresholdField: StreakNumericField;
  readonly thresholdTitleKey: string;
  readonly thresholdDescriptionKey: string;
  readonly boostFields: readonly StreakNumericField[];
}

type StreakPreviewState =
  | { readonly kind: 'disabled' }
  | { readonly kind: 'incomplete' }
  | {
      readonly kind: 'ready';
      readonly main: string;
      readonly boost: string | null;
      readonly dayRule: string | null;
    };

const REWARD_FIELDS: readonly StreakNumericField[] = ['bonusXp', 'bonusCoins'];

const GROUP_SECTIONS: Readonly<Record<StreakSettingsGroup, GroupSectionConfig>> = {
  dailyGoal: {
    thresholdField: 'targetChallenges',
    thresholdTitleKey: 'courses.streaks.editor.sections.thresholdDailyGoalTitle',
    thresholdDescriptionKey: 'courses.streaks.editor.sections.thresholdDailyGoalDescription',
    boostFields: [],
  },
  dailyStreak: {
    thresholdField: 'minDays',
    thresholdTitleKey: 'courses.streaks.editor.sections.thresholdDailyStreakTitle',
    thresholdDescriptionKey: 'courses.streaks.editor.sections.thresholdDailyStreakDescription',
    boostFields: ['boostEveryDays', 'boostStepPercent', 'boostMaxPercent'],
  },
  challengeStreak: {
    thresholdField: 'minChallenges',
    thresholdTitleKey: 'courses.streaks.editor.sections.thresholdChallengeStreakTitle',
    thresholdDescriptionKey: 'courses.streaks.editor.sections.thresholdChallengeStreakDescription',
    boostFields: ['boostEveryChallenges', 'boostStepPercent', 'boostMaxPercent'],
  },
};

const FIELD_UNIT_KEYS: Readonly<Record<StreakNumericField, string>> = {
  targetChallenges: 'courses.streaks.units.challenges',
  minDays: 'courses.streaks.units.days',
  minChallenges: 'courses.streaks.units.challenges',
  bonusXp: 'courses.streaks.units.xp',
  bonusCoins: 'courses.streaks.units.coins',
  boostEveryDays: 'courses.streaks.units.days',
  boostEveryChallenges: 'courses.streaks.units.challenges',
  boostStepPercent: 'courses.streaks.units.percent',
  boostMaxPercent: 'courses.streaks.units.percent',
};

const FIELD_LABEL_OVERRIDES: Partial<Record<StreakNumericField, string>> = {
  boostStepPercent: 'courses.streaks.editor.fieldLabels.boostStepPercent',
  boostMaxPercent: 'courses.streaks.editor.fieldLabels.boostMaxPercent',
};

function isStreakGroup(value: string): value is StreakSettingsGroup {
  return (STREAK_GROUPS as readonly string[]).includes(value);
}

function parseWholeNumber(raw: string | undefined): number | null {
  const normalized = (raw ?? '').trim();
  if (!/^\d+$/.test(normalized)) return null;
  const parsed = Number(normalized);
  return Number.isSafeInteger(parsed) ? parsed : null;
}

function findFirstGroupWithPaths(paths: Iterable<string>): StreakSettingsGroup | null {
  const list = [...paths];
  for (const group of STREAK_GROUPS) {
    const prefix = `${group}.`;
    if (list.some(path => path.startsWith(prefix))) return group;
  }
  return null;
}

function rewardVariant(xp: number, coins: number): 'Both' | 'Xp' | 'Coins' | 'None' {
  if (xp > 0 && coins > 0) return 'Both';
  if (xp > 0) return 'Xp';
  if (coins > 0) return 'Coins';
  return 'None';
}

function isControlDisabled(element: HTMLElement): boolean {
  return element.hasAttribute('disabled') || element.getAttribute('aria-disabled') === 'true';
}

/** Presentational editor; hands over the complete validated settings without performing HTTP calls. */
@Component({
  selector: 'app-cohort-streak-settings-editor',
  imports: [
    GenericBadge,
    GenericCard,
    GenericConfirmModal,
    GenericIcon,
    GenericInput,
    GenericSelect,
    GenericSwitch,
    GenericTabs,
    HelpHintComponent,
    TPipe,
  ],
  templateUrl: './cohort-streak-settings-editor.component.html',
  styleUrl: './cohort-streak-settings-editor.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortStreakSettingsEditorComponent {
  private readonly element = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly i18n = inject(I18nPort);
  readonly settings = input.required<CohortStreakSettings>();
  readonly readOnly = input(false);
  readonly saving = input(false);
  readonly serverFields = input<ReadonlySet<string>>(new Set());
  readonly changed = output<void>();
  readonly draft = linkedSignal(() => streakSettingsDraft(this.settings()));
  readonly dirty = computed(
    () => JSON.stringify(this.draft()) !== JSON.stringify(streakSettingsDraft(this.settings())),
  );
  /** Whether the draft holds changes that cannot be saved as typed. */
  readonly invalid = computed(() => this.dirty() && !this.payload());
  readonly errors = computed(() => streakSettingsErrors(this.draft()));
  readonly touched = linkedSignal(() => {
    this.settings();
    return new Set<string>();
  });
  readonly submitted = linkedSignal(() => {
    this.settings();
    return false;
  });
  /** Active tab: opens on the first group with errors if any, otherwise dailyGoal. */
  readonly activeTab = linkedSignal<StreakSettingsGroup>(() => {
    const initialErrors = streakSettingsErrors(streakSettingsDraft(this.settings()));
    const server = untracked(() => this.serverFields());
    return (
      findFirstGroupWithPaths(server) ??
      findFirstGroupWithPaths(Object.keys(initialErrors)) ??
      'dailyGoal'
    );
  });
  readonly groups = STREAK_GROUPS;
  protected readonly rewardFields = REWARD_FIELDS;
  protected readonly help = COURSES_HELP_TOPICS;
  /** Help beside each streak, explaining its harder fields. */
  protected readonly groupHelp: Readonly<Record<StreakSettingsGroup, HelpTopic>> = {
    dailyGoal: COURSES_HELP_TOPICS.streakDailyGoal,
    dailyStreak: COURSES_HELP_TOPICS.streakDailyStreak,
    challengeStreak: COURSES_HELP_TOPICS.streakChallengeStreak,
  };
  readonly fields = STREAK_FIELDS;
  /** The zone of the platform, which decides the day of every streak; it is not editable. */
  protected readonly timezone = timezoneLabel(PLATFORM_TIME_ZONE);
  readonly leaveOpen = signal(false);
  private pendingLeave: Promise<boolean> | null = null;
  private resolveLeave: ((allow: boolean) => void) | null = null;

  protected readonly activeEnabled = computed(() => this.draft().groups[this.activeTab()].enabled);
  protected readonly activeConfig = computed<GroupSectionConfig>(
    () => GROUP_SECTIONS[this.activeTab()],
  );

  /** Tab items with text and icon status indicators that never rely on color alone. */
  protected readonly tabItems = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    const draft = this.draft();
    return STREAK_GROUPS.map(group => {
      const enabled = draft.groups[group].enabled;
      const name = this.i18n.t(`courses.streaks.groups.${group}`);
      return {
        id: group,
        label: this.i18n.t(
          enabled ? 'courses.streaks.editor.tabActive' : 'courses.streaks.editor.tabInactive',
          { name },
        ),
        icon: enabled ? 'check' : undefined,
      };
    });
  });

  /** Live student-facing preview computed from the current draft for the active tab. */
  protected readonly preview = computed<StreakPreviewState>(() => {
    this.i18n.lang();
    const group = this.activeTab();
    const draft = this.draft();
    const groupDraft = draft.groups[group];
    if (!groupDraft.enabled) return { kind: 'disabled' };

    const prefix = `${group}.`;
    const hasErrors = Object.keys(this.errors()).some(path => path.startsWith(prefix));
    if (hasErrors) return { kind: 'incomplete' };

    const config = GROUP_SECTIONS[group];
    const count = parseWholeNumber(groupDraft.values[config.thresholdField]);
    const xp = parseWholeNumber(groupDraft.values.bonusXp);
    const coins = parseWholeNumber(groupDraft.values.bonusCoins);
    if (count === null || xp === null || coins === null) return { kind: 'incomplete' };

    const target = this.i18n.t(
      `courses.streaks.preview.${group}Target${count === 1 ? 'One' : 'Many'}`,
      { count },
    );
    const coinsText = this.i18n.t(
      coins === 1 ? 'courses.streaks.preview.coinsOne' : 'courses.streaks.preview.coinsMany',
      { coins },
    );
    const main = this.i18n.t(`courses.streaks.preview.${group}${rewardVariant(xp, coins)}`, {
      target,
      xp,
      coins: coinsText,
    });

    let boost: string | null = null;
    if (group === 'dailyStreak' || group === 'challengeStreak') {
      const everyField: StreakNumericField =
        group === 'dailyStreak' ? 'boostEveryDays' : 'boostEveryChallenges';
      const every = parseWholeNumber(groupDraft.values[everyField]);
      const step = parseWholeNumber(groupDraft.values.boostStepPercent);
      const max = parseWholeNumber(groupDraft.values.boostMaxPercent);
      if (every === null || step === null || max === null) return { kind: 'incomplete' };
      if (step > 0 && max > 0 && every > 0) {
        boost = this.i18n.t(`courses.streaks.preview.${group}Boost${every === 1 ? 'One' : ''}`, {
          step,
          every,
          max,
        });
      }
    }

    return {
      kind: 'ready',
      main,
      boost,
      dayRule: group === 'dailyStreak' ? draft.dayRule : null,
    };
  });

  constructor() {
    inject(DestroyRef).onDestroy(() => this.finishLeave(false));
    effect(() => {
      const fields = this.serverFields();
      if (fields.size) this.focusInvalidField();
    });
  }

  readonly minimum = streakFieldMinimum;
  readonly maximum = streakFieldMaximum;

  selectTab(id: string): void {
    if (isStreakGroup(id)) this.activeTab.set(id);
  }

  protected fieldUnitKey(field: StreakNumericField): string {
    return FIELD_UNIT_KEYS[field];
  }

  protected fieldLabelKey(field: StreakNumericField): string {
    return FIELD_LABEL_OVERRIDES[field] ?? `courses.streaks.fields.${field}`;
  }

  updateRule(value: string): void {
    if (this.locked() || !this.draft().groups.dailyStreak.enabled) return;
    this.draft.update(draft => ({ ...draft, dayRule: value }));
    this.touch('dailyStreak.dayRule');
  }

  updateEnabled(group: StreakSettingsGroup, enabled: boolean): void {
    if (this.locked()) return;
    this.draft.update(draft => ({
      ...draft,
      groups: { ...draft.groups, [group]: { ...draft.groups[group], enabled } },
    }));
    this.changed.emit();
  }

  updateNumber(group: StreakSettingsGroup, field: StreakNumericField, value: string): void {
    if (this.locked() || !this.draft().groups[group].enabled) return;
    this.draft.update(draft => ({
      ...draft,
      groups: {
        ...draft.groups,
        [group]: {
          ...draft.groups[group],
          values: { ...draft.groups[group].values, [field]: value },
        },
      },
    }));
    this.touch(`${group}.${field}`);
  }

  fieldError(path: string): string {
    if (this.serverFields().has(path)) return 'courses.streaks.validation.server';
    return this.submitted() || this.touched().has(path) ? (this.errors()[path] ?? '') : '';
  }

  /** The complete settings ready to save, or null while the draft has invalid fields. */
  payload(): CohortStreakSettings | null {
    return streakSettingsPayload(this.draft());
  }

  /** Shows the error of every invalid field, even the ones not touched yet, and focuses the first one. */
  showErrors(): void {
    this.submitted.set(true);
    this.focusInvalidField();
  }

  discard(): void {
    if (this.locked()) return;
    this.draft.set(streakSettingsDraft(this.settings()));
    this.touched.set(new Set());
    this.submitted.set(false);
    this.changed.emit();
  }

  locked(): boolean {
    return this.readOnly() || this.saving();
  }

  canLeave(): boolean | Promise<boolean> {
    if (this.saving()) return false;
    if (!this.dirty() || this.readOnly()) return true;
    if (this.pendingLeave) return this.pendingLeave;
    this.leaveOpen.set(true);
    this.pendingLeave = new Promise(resolve => {
      this.resolveLeave = resolve;
    });
    return this.pendingLeave;
  }

  finishLeave(allow: boolean): void {
    const resolve = this.resolveLeave;
    this.resolveLeave = null;
    this.pendingLeave = null;
    this.leaveOpen.set(false);
    resolve?.(allow);
  }

  /**
   * Switches to the first tab holding an error, if any, and focuses its first invalid field.
   * When that field is disabled because the group is off, focuses the group's enable switch instead.
   */
  focusInvalidField(): void {
    const invalidGroup = this.firstErrorGroup();
    if (invalidGroup) this.activeTab.set(invalidGroup);
    afterNextRender(
      () => {
        const root = this.element.nativeElement;
        const invalid = root.querySelector<HTMLElement>('[aria-invalid="true"]');
        if (invalid && !isControlDisabled(invalid)) {
          invalid.focus();
          return;
        }
        if (invalidGroup && !this.draft().groups[invalidGroup].enabled && !this.locked()) {
          root.querySelector<HTMLElement>('.switch-cell [role="switch"]')?.focus();
        }
      },
      { injector: this.injector },
    );
  }

  private firstErrorGroup(): StreakSettingsGroup | null {
    const fromServer = findFirstGroupWithPaths(this.serverFields());
    if (fromServer) return fromServer;
    const errorPaths = Object.keys(this.errors());
    const visiblePaths = errorPaths.filter(path => this.fieldError(path) !== '');
    return findFirstGroupWithPaths(visiblePaths) ?? findFirstGroupWithPaths(errorPaths);
  }

  private touch(path: string): void {
    this.touched.update(current => new Set([...current, path]));
    this.changed.emit();
  }

  /** Options are supplied translated by the template, keeping this component free of services. */
  ruleOptions(anyPassed: string, dailyGoal: string): GenericSelectOption[] {
    return [
      { value: 'ANY_PASSED', label: anyPassed },
      { value: 'DAILY_GOAL', label: dailyGoal },
    ];
  }
}
