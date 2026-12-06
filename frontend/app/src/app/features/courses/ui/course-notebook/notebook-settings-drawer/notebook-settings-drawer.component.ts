import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  model,
  output,
  signal,
  untracked,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericDrawer,
  GenericInput,
  GenericOptionCard,
  GenericOptionCards,
  GenericSelect,
  GenericSelectOption,
  GenericSwitch,
  GenericTabItem,
  GenericTabs,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import {
  NotebookAnswerLength,
  NotebookDepth,
  NotebookKeyModel,
  NotebookKeyReason,
  NotebookKeySource,
  NotebookProfile,
  NotebookProfileInput,
  NotebookTeachingStyle,
  NotebookTone,
} from '../../../data-access/notebook.models';

/** Letters, numbers, spaces and `. ' -` only, as the backend validates `display_name`. */
const DISPLAY_NAME = /^[\p{L}\p{N} .'-]*$/u;

/** The two tabs of the settings: how the assistant explains, and the key it answers with. */
export type NotebookSettingsTab = 'assistant' | 'key';

type OptionField = 'tone' | 'teachingStyle' | 'depth' | 'answerLength';

/** "Guardar" after "Restablecer de cero": which saved profiles to drop. */
export interface NotebookProfileRestore {
  /** "Usar en todas" was on: the default profile goes too. */
  readonly everywhere: boolean;
  /** The conversation has a profile of its own; an inherited one has nothing to drop. */
  readonly ownProfile: boolean;
}

/**
 * What "Guardar" applies; only what changed is present. The key goes first: if it cannot be
 * chosen, nothing else is saved.
 */
export interface NotebookSettingsChanges {
  /** The key chosen, when it is not the one that was chosen. */
  readonly key?: NotebookKeySource;
  /** The model of the own key picked, when it changed; `null` goes back to the default one. */
  readonly model?: NotebookKeyModelChange;
  /** The profile to save (`PUT .../profile`). */
  readonly profile?: NotebookProfileInput;
  /** "Restablecer de cero": the saved profiles to drop instead of saving a blank one. */
  readonly restore?: NotebookProfileRestore;
}

/** The model the own key answers with (`PUT .../key/model`). */
export interface NotebookKeyModelChange {
  readonly deploymentId: string | null;
}

/** Reasons that keep the own key from answering at all in the course: it cannot be chosen. */
const OWN_KEY_BLOCKED: readonly NotebookKeyReason[] = [
  'SWITCH_OFF',
  'NO_KEY',
  'PROVIDER_MISMATCH',
  'NO_COURSE_MODEL',
];

/** What the student is editing in "Asistente"; nothing of it is saved until "Guardar". */
export interface NotebookAssistantDraft {
  readonly displayName: string;
  readonly tone: string;
  readonly teachingStyle: string;
  readonly depth: string;
  readonly answerLength: string;
  readonly instructions: string;
  /** "Usar en todas mis conversaciones": also save it as the default profile. */
  readonly saveAsDefault: boolean;
}

/**
 * The draft of a saved profile. "Usar en todas mis conversaciones" starts off in a conversation,
 * even one that inherits the default, so a change there stays there unless the student turns it
 * on. In the default conversation the profile saved is the default one: on, and fixed.
 */
export function draftFromProfile(
  profile: NotebookProfile,
  inConversation: boolean,
): NotebookAssistantDraft {
  return {
    displayName: profile.displayName ?? '',
    tone: profile.tone,
    teachingStyle: profile.teachingStyle,
    depth: profile.depth,
    answerLength: profile.answerLength,
    instructions: profile.instructions ?? '',
    saveAsDefault: !inConversation,
  };
}

/**
 * The draft "Restablecer de cero" leaves: no name, no instructions and no option chosen. The
 * front picks no value for the student; "Usar en todas" keeps what it said.
 */
export function blankDraft(current: NotebookAssistantDraft): NotebookAssistantDraft {
  return {
    displayName: '',
    tone: '',
    teachingStyle: '',
    depth: '',
    answerLength: '',
    instructions: '',
    saveAsDefault: current.saveAsDefault,
  };
}

/** Whether nothing is written nor chosen: "Restablecer de cero" would change nothing. */
export function isBlank(draft: NotebookAssistantDraft): boolean {
  return sameDraft(draft, blankDraft(draft));
}

/**
 * The body of `PUT .../profile` for a draft. What is empty or not chosen is left out: the
 * contract lets every field be missing.
 */
export function profileInput(
  draft: NotebookAssistantDraft,
  inConversation: boolean,
): NotebookProfileInput {
  const name = draft.displayName.trim();
  const instructions = draft.instructions.trim();
  return {
    ...(name ? { displayName: name } : {}),
    ...(draft.tone ? { tone: draft.tone as NotebookTone } : {}),
    ...(draft.teachingStyle ? { teachingStyle: draft.teachingStyle as NotebookTeachingStyle } : {}),
    ...(draft.depth ? { depth: draft.depth as NotebookDepth } : {}),
    ...(draft.answerLength ? { answerLength: draft.answerLength as NotebookAnswerLength } : {}),
    ...(instructions ? { instructions } : {}),
    ...(inConversation && draft.saveAsDefault ? { saveAsDefault: true } : {}),
  };
}

function sameDraft(a: NotebookAssistantDraft, b: NotebookAssistantDraft): boolean {
  return (Object.keys(a) as (keyof NotebookAssistantDraft)[]).every(key =>
    typeof a[key] === 'string'
      ? String(a[key]).trim() === String(b[key]).trim()
      : a[key] === b[key],
  );
}

/** One group of options of the assistant, shown as same-width buttons in a grid. */
interface OptionGroup {
  readonly field: OptionField;
  readonly columns: number;
  readonly options: readonly GenericSelectOption[];
}

/**
 * "Configuración" of the notebook: how the assistant explains ("Asistente") and the key it answers
 * with ("Key y modelo"). Everything is a draft copied from what is saved each time it opens:
 * "Guardar" applies it, while "Cancelar", the close button, Esc or a click outside drop it.
 */
@Component({
  selector: 'app-notebook-settings-drawer',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    // Applied by its selector to the <generic-drawer> below (focus trap and return), not by an
    // attribute; check:overlay-focus asks for it in every component with a modal or a drawer.
    OverlayFocusDirective,
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericDrawer,
    GenericInput,
    GenericOptionCards,
    GenericSelect,
    GenericSwitch,
    GenericTabs,
    GenericTextarea,
    TPipe,
  ],
  templateUrl: './notebook-settings-drawer.component.html',
  styleUrl: './notebook-settings-drawer.component.css',
})
export class NotebookSettingsDrawerComponent {
  private readonly i18n = inject(I18nPort);

  readonly open = model(false);
  /** The profile in force in the conversation on screen; `undefined` while it loads. */
  readonly profile = input<NotebookProfile | undefined>(undefined);
  readonly profileFailed = input(false);
  /** A conversation (not the default one) is on screen: its profile can stay its own. */
  readonly inConversation = input(false);
  readonly saving = input(false);
  /** Message of the last failed save, already translated. */
  readonly error = input<string | null>(null);
  /** The tab each opening starts on: "Usar la key del curso" in the chat opens on the key. */
  readonly startTab = input<NotebookSettingsTab>('assistant');
  /** The key the student chose. */
  readonly keySource = input<NotebookKeySource>('course');
  readonly hasOwnKey = input(false);
  /** Why the own key does not answer (`key.reason`), if it does not. */
  readonly keyReason = input<NotebookKeyReason | null>(null);
  /** Providers the course models run on, already joined ("OpenAI, Anthropic"). */
  readonly courseProviders = input('');
  /** Interactions a day with the own key; `null` when the backend does not say it. */
  readonly ownDailyLimit = input<number | null>(null);
  /** What the course key gives, already written ("Interacciones 34/40 · créditos 12.50"). */
  readonly courseKeySummary = input('');
  /** Choosing the key needs a backend that can save it; with the flag off it only shows. */
  readonly keyChoiceEnabled = input(false);
  /** Models the teacher enabled for the student keys; empty until the backend sends them. */
  readonly studentModels = input<readonly NotebookKeyModel[]>([]);
  /** The model the student chose for the own key; `null` for the default one. */
  readonly chosenModelId = input<string | null>(null);

  /**
   * "Guardar" with something changed: the key chosen, the profile, or what "Restablecer de cero"
   * drops (`DELETE .../profile`) instead of saving a blank profile, so a conversation inherits the
   * default again and the default goes back to the base.
   */
  readonly save = output<NotebookSettingsChanges>();
  readonly reloadProfile = output<void>();
  /** The student confirmed leaving for their keys in the profile. */
  readonly manageKeys = output<void>();

  protected readonly tab = signal<NotebookSettingsTab>('assistant');
  protected readonly draft = signal<NotebookAssistantDraft | null>(null);
  protected readonly keyDraft = signal<NotebookKeySource>('course');
  /** The key shown when the drawer opened: "Guardar" sends the key only if it changed. */
  private readonly keyStart = signal<NotebookKeySource>('course');
  /** Another key was chosen than the one shown on opening. */
  protected readonly keyChanged = computed(
    () => this.keyChoiceEnabled() && this.keyDraft() !== this.keyStart(),
  );
  /** The model picked; '' stands for the default one. */
  protected readonly modelDraft = signal('');
  /** The student picked a model since opening; until then the draft follows the saved one. */
  private modelPicked = false;
  /**
   * Another model was picked for the own key than the one the student chose. Only while the list
   * shows: without models there is nothing to pick, and nothing is sent.
   */
  protected readonly modelChanged = computed(
    () =>
      this.keyChoiceEnabled() &&
      this.keyDraft() === 'student' &&
      this.studentModels().length > 0 &&
      this.modelDraft() !== (this.chosenModelId() ?? ''),
  );
  protected readonly resetOpen = signal(false);
  protected readonly leaveOpen = signal(false);
  private wasOpen = false;

  protected readonly tabs = computed<GenericTabItem[]>(() => [
    { id: 'assistant', label: this.i18n.t('courses.notebook.settings.tabs.assistant') },
    { id: 'key', label: this.i18n.t('courses.notebook.settings.tabs.key') },
  ]);

  /** Nothing written nor chosen: "Restablecer de cero" would change nothing. */
  protected readonly blank = computed(() => {
    const draft = this.draft();
    return !draft || isBlank(draft);
  });

  /** A conversation that follows the default: it has no profile of its own to drop. */
  protected readonly inherits = computed(
    () => this.inConversation() && this.profile()?.source !== 'conversation',
  );
  /**
   * "Guardar" after "Restablecer de cero" in a conversation that inherits, with "Usar en todas"
   * off: nothing can be dropped, so the drawer says so instead of closing with nothing done.
   */
  protected readonly inheritedNotice = signal(false);

  /**
   * In a conversation only its own profile is dropped: the confirmation says so, and says that one
   * that inherits needs "Usar en todas" on to go back to the base.
   */
  protected readonly resetMessage = computed(() => {
    if (!this.inConversation() || this.draft()?.saveAsDefault) {
      return 'courses.notebook.settings.resetConfirm.message';
    }
    return this.inherits()
      ? 'courses.notebook.settings.resetConfirm.messageInherited'
      : 'courses.notebook.settings.resetConfirm.messageConversation';
  });

  protected readonly nameInvalid = computed(
    () => !DISPLAY_NAME.test(this.draft()?.displayName ?? ''),
  );

  protected readonly groups = computed<OptionGroup[]>(() => {
    const profile = this.profile();
    if (!profile) return [];
    const fields: OptionField[] = ['tone', 'teachingStyle', 'depth', 'answerLength'];
    return fields.map(field => {
      const values: readonly string[] = profile.options[field];
      return {
        field,
        columns: values.length === 3 ? 3 : 2,
        options: values.map(value => ({
          value,
          label: this.i18n.t(`courses.notebook.profile.${field}.${value}`),
        })),
      };
    });
  });

  /** The own key cannot answer in the course at all: no key, another provider, switched off. */
  protected readonly ownBlocked = computed(() => {
    const reason = this.keyReason();
    return !this.hasOwnKey() || (reason !== null && OWN_KEY_BLOCKED.includes(reason));
  });

  /** The own key is chosen but its provider rejects it; it stays chosen until the student says. */
  protected readonly ownFailing = computed(
    () => !this.ownBlocked() && this.keyReason() === 'KEY_FAILING',
  );

  protected readonly keyOptions = computed<GenericOptionCard[]>(() => {
    const course = this.courseKeySummary();
    return [
      {
        value: 'course',
        title: this.i18n.t('courses.notebook.settings.key.course'),
        icon: 'users',
        ...(course ? { description: course } : {}),
      },
      this.ownOption(),
    ];
  });

  /** "Predeterminado" first, then each model; the provider only shows when there is more than one. */
  protected readonly modelOptions = computed<GenericSelectOption[]>(() => {
    const models = this.studentModels();
    const mixed = new Set(models.map(model => model.provider)).size > 1;
    return [
      { value: '', label: this.i18n.t('courses.notebook.settings.key.modelDefault') },
      ...models.map(model => ({
        value: model.deploymentId,
        label: mixed ? `${model.providerLabel} · ${model.displayName}` : model.displayName,
      })),
    ];
  });

  constructor() {
    // Each opening copies what is saved; closing in any way but "Guardar" drops the draft.
    effect(() => {
      const open = this.open();
      const profile = this.profile();
      untracked(() => {
        if (!open) {
          this.wasOpen = false;
          this.draft.set(null);
          this.inheritedNotice.set(false);
          this.resetOpen.set(false);
          this.leaveOpen.set(false);
          return;
        }
        if (!this.wasOpen) {
          this.wasOpen = true;
          this.tab.set(this.startTab());
          // A chosen own key that can no longer answer shows the course key, the one in use.
          const start = this.ownBlocked() ? 'course' : this.keySource();
          this.keyStart.set(start);
          this.keyDraft.set(start);
          this.modelPicked = false;
          this.modelDraft.set(this.chosenModelId() ?? '');
        }
        if (this.draft() === null && profile) {
          this.draft.set(draftFromProfile(profile, this.inConversation()));
        }
      });
    });
    // The saved model can arrive (or change) after opening: the draft follows it until the student
    // picks one, so "Guardar" never sends "Predeterminado" in place of a model nobody touched.
    effect(() => {
      const chosen = this.chosenModelId();
      untracked(() => {
        if (!this.modelPicked) this.modelDraft.set(chosen ?? '');
      });
    });
  }

  /** "Mi key": its daily cap, why it cannot be chosen, or that it is not answering. */
  private ownOption(): GenericOptionCard {
    const title = this.i18n.t('courses.notebook.settings.key.own');
    if (this.ownBlocked()) {
      return {
        value: 'student',
        title,
        icon: 'key',
        disabled: true,
        disabledReason: this.ownBlockedReason(),
      };
    }
    const cap = this.ownDailyLimit();
    const description =
      cap === null
        ? this.i18n.t('courses.notebook.settings.key.ownSummaryNoCap')
        : this.i18n.t('courses.notebook.settings.key.ownSummary', { cap });
    if (this.ownFailing()) {
      return {
        value: 'student',
        title,
        icon: 'key',
        description: this.i18n.t('courses.notebook.settings.key.ownFailing'),
        tag: this.i18n.t('courses.notebook.settings.key.ownFailingTag'),
        tagTone: 'danger',
      };
    }
    return { value: 'student', title, icon: 'key', description };
  }

  private ownBlockedReason(): string {
    const reason = this.keyReason();
    if (!this.hasOwnKey() || reason === 'NO_KEY') {
      return this.i18n.t('courses.notebook.settings.key.ownMissing');
    }
    if (reason === 'PROVIDER_MISMATCH') {
      return this.i18n.t('courses.notebook.key.providerMismatch', {
        providers: this.courseProviders(),
      });
    }
    if (reason === 'NO_COURSE_MODEL') return this.i18n.t('courses.notebook.key.noCourseModel');
    return this.i18n.t('courses.notebook.settings.key.ownSwitchOff');
  }

  protected onTab(id: string): void {
    this.tab.set(id === 'key' ? 'key' : 'assistant');
  }

  protected patch(changes: Partial<NotebookAssistantDraft>): void {
    const draft = this.draft();
    if (draft) this.draft.set({ ...draft, ...changes });
    this.inheritedNotice.set(false);
  }

  /** Chooses an option; the one already chosen, touched again, is left unchosen. */
  protected pick(field: OptionField, value: string): void {
    this.patch({ [field]: this.value(field) === value ? '' : value });
  }

  protected value(field: OptionField): string {
    return this.draft()?.[field] ?? '';
  }

  protected pickKey(value: string | undefined): void {
    if (!this.keyChoiceEnabled()) return;
    if (value === 'course' || (value === 'student' && !this.ownBlocked())) {
      this.keyDraft.set(value);
    }
  }

  /** The model of the own key picked in the list; '' is "Predeterminado". */
  protected pickModel(value: string): void {
    this.modelPicked = true;
    this.modelDraft.set(value);
  }

  /** Confirmed "Restablecer de cero": only the draft changes, until "Guardar". */
  protected resetDraft(): void {
    const draft = this.draft();
    if (draft) this.draft.set(blankDraft(draft));
  }

  protected cancel(): void {
    this.open.set(false);
  }

  /**
   * Applies the drafts: the key, when another one was chosen, and the profile. A profile equal to
   * what is saved sends nothing, and a blank one drops what was saved. Nothing changed only closes.
   */
  protected submit(): void {
    const draft = this.draft();
    const profile = this.profile();
    if (this.nameInvalid() || this.saving()) return;
    const keyChange: NotebookSettingsChanges = {
      ...(this.keyChanged() ? { key: this.keyDraft() } : {}),
      ...(this.modelChanged() ? { model: { deploymentId: this.modelDraft() || null } } : {}),
    };
    const keyChanges = Object.keys(keyChange).length > 0;
    // A profile that could not be read leaves the key and its model alone to save.
    if (!draft || !profile) {
      if (keyChanges) this.save.emit(keyChange);
      return;
    }
    if (sameDraft(draft, draftFromProfile(profile, this.inConversation()))) {
      if (keyChanges) this.save.emit(keyChange);
      else this.open.set(false);
      return;
    }
    if (isBlank(draft)) {
      if (this.inherits() && !draft.saveAsDefault) {
        this.inheritedNotice.set(true);
        return;
      }
      this.save.emit({
        ...keyChange,
        restore: { everywhere: draft.saveAsDefault, ownProfile: profile.source === 'conversation' },
      });
      return;
    }
    this.save.emit({ ...keyChange, profile: profileInput(draft, this.inConversation()) });
  }
}
