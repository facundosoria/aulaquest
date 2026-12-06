import {
  ChangeDetectionStrategy,
  Component,
  OnDestroy,
  computed,
  effect,
  inject,
  linkedSignal,
  signal,
  viewChild,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericDrawer,
  GenericEmptyState,
  GenericInput,
  GenericSegmented,
  GenericSegmentedOption,
  GenericSkeleton,
  GenericTitle,
  GenericViewToggle,
} from '@2026-p4-fe/ui';

import { LocalDateTimePipe } from '../../../../core/format';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  ViewMode,
  persistViewMode,
  readPersistedViewMode,
} from '../../../../core/utils/persisted-view-mode.util';
import { LlmRemoveProviderModalComponent } from '../../../admin/slices/09-llm-providers/ui/llm-remove-provider-modal/llm-remove-provider-modal.component';
import { AssistantKeyFacade } from '../../data-access/assistant-key.facade';
import { AssistantKeyItem, CHATGPT_CODEX_PROVIDER } from '../../data-access/assistant-key.models';
import { ChatGptCodexLoginFacade } from '../../data-access/chatgpt-codex-login.facade';
import { AssistantKeyCoursesComponent } from '../../ui/assistant-key-courses/assistant-key-courses.component';
import {
  AssistantKeyProviderComponent,
  AssistantKeyProviderMethod,
} from '../../ui/assistant-key-provider/assistant-key-provider.component';
import { ChatGptCodexConnectComponent } from '../../ui/chatgpt-codex-connect/chatgpt-codex-connect.component';

const VIEW_KEY = 'tpi.view.profile.assistantKey';

type ProviderFilter = 'all' | 'connected' | 'idle';

/** One provider the page draws, as a card or as a row. */
interface ProviderRow {
  readonly provider: string;
  readonly label: string;
  readonly method: AssistantKeyProviderMethod;
  readonly storedKey: AssistantKeyItem | undefined;
  readonly courseCount: number;
}

/**
 * Perfil → Mi key de IA: the student connects the providers some of their courses admit, as cards
 * or as a list. Each one opens a drawer: ChatGPT with a device login, the others with a key of
 * their own, one per provider, which can be the primary or the backup. Below, the page shows which
 * key each course will use.
 *
 * The default view is cards, remembered per person.
 *
 * The key is write-only and this page never keeps it: there is no signal, form or field with its
 * value. It lives only in the `GenericInput` while the person types; it is read from there when
 * they submit, handed to the facade and cleared from the input right away, and also when the
 * provider changes and when the view is destroyed.
 */
@Component({
  selector: 'app-assistant-key-page',
  imports: [
    AssistantKeyCoursesComponent,
    AssistantKeyProviderComponent,
    ChatGptCodexConnectComponent,
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericDrawer,
    GenericEmptyState,
    GenericInput,
    GenericSegmented,
    GenericSkeleton,
    GenericTitle,
    GenericViewToggle,
    LlmRemoveProviderModalComponent,
    LocalDateTimePipe,
    OverlayFocusDirective,
    TPipe,
  ],
  providers: [ChatGptCodexLoginFacade],
  templateUrl: './assistant-key-page.component.html',
  styleUrl: './assistant-key-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AssistantKeyPageComponent implements OnDestroy {
  protected readonly facade = inject(AssistantKeyFacade);
  private readonly i18n = inject(I18nPort);
  private readonly codexLogin = inject(ChatGptCodexLoginFacade);

  /** The key input of the kit: the only place the typed key lives. */
  private readonly keyInput = viewChild(GenericInput);

  protected readonly codexProvider = CHATGPT_CODEX_PROVIDER;
  /** The organization turned student keys off: the page says so and keeps everything else. */
  protected readonly studentKeysOff = computed(
    () => this.facade.overview()?.studentKeysEnabled === false,
  );
  protected readonly mode = signal<ViewMode>(readPersistedViewMode(VIEW_KEY));
  protected readonly filter = signal<ProviderFilter>('all');

  /** Providers the API key form may offer: Codex is connected with a device login, never a key. */
  protected readonly apiKeyProviders = computed(() =>
    this.facade.offeredProviders().filter(item => item.provider !== CHATGPT_CODEX_PROVIDER),
  );
  protected readonly codexKey = computed(() => this.facade.keyOf(CHATGPT_CODEX_PROVIDER));

  /**
   * Every provider on screen: the ones a course admits, and the stored keys of providers no course
   * admits any more, which stay so the person can delete them.
   */
  protected readonly rows = computed<readonly ProviderRow[]>(() => {
    const offered = this.facade.offeredProviders().map(item => item.provider);
    const stored = this.facade
      .keys()
      .map(key => key.provider)
      .filter(provider => !offered.includes(provider));
    return [...offered, ...stored].map(provider => ({
      provider,
      label: this.facade.labelOf(provider),
      method: provider === CHATGPT_CODEX_PROVIDER ? 'account' : 'key',
      storedKey: this.facade.keyOf(provider),
      courseCount: this.courseCount(provider),
    }));
  });
  protected readonly visibleRows = computed(() =>
    this.rows().filter(row => {
      const filter = this.filter();
      return filter === 'all' || (filter === 'connected') === (row.storedKey !== undefined);
    }),
  );
  protected readonly connectedCount = computed(
    () => this.rows().filter(row => row.storedKey !== undefined).length,
  );
  protected readonly filterOptions = computed<GenericSegmentedOption[]>(() => [
    { value: 'all', label: this.i18n.t('profile.assistantKey.filter.all') },
    { value: 'connected', label: this.i18n.t('profile.assistantKey.filter.connected') },
    { value: 'idle', label: this.i18n.t('profile.assistantKey.filter.idle') },
  ]);

  /** Provider whose drawer is open; empty when none is. */
  protected readonly drawer = signal('');
  protected readonly keyDrawerOpen = computed(
    () => this.drawer() !== '' && this.drawer() !== CHATGPT_CODEX_PROVIDER,
  );

  protected readonly provider = linkedSignal(() => this.apiKeyProviders()[0]?.provider ?? '');
  protected readonly consentAccepted = signal(false);
  /** Provider whose key the delete confirmation is about; empty when it is closed. */
  protected readonly deleteTarget = signal('');

  protected readonly storedKey = computed(() => this.facade.keyOf(this.provider()));
  /** Why the saved key of the open provider is not working, when it is not. */
  protected readonly problem = computed(() => {
    const key = this.storedKey();
    if (key?.status === 'SUSPENDED') return 'profile.assistantKey.suspended';
    if (key?.status === 'FAILING' && key.lastFailureReason) {
      return `profile.assistantKey.failure.${key.lastFailureReason}`;
    }
    return null;
  });
  /** A stored key of a provider no course admits, or the organization stopped offering, can only be deleted. */
  protected readonly replaceable = computed(
    () => this.facade.isOffered(this.provider()) && this.facade.isKeyOffered(this.provider()),
  );
  /** Whether the organization still offers the provider at all, to tell why the key is kept. */
  protected readonly keyOffered = computed(() => this.facade.isKeyOffered(this.provider()));
  protected readonly busy = computed(() => this.facade.busy() !== null);
  /** Only a yes/no about the input, never its content. */
  private readonly hasKey = computed(() => (this.keyInput()?.value() ?? '').trim().length > 0);
  /** Prefix the selected provider's key must start with; `null` when the backend does not validate it. */
  protected readonly keyPrefix = computed(() => this.facade.prefixOf(this.provider()));
  /** Only a yes/no: the typed key starts with something other than the provider's prefix. */
  protected readonly prefixMismatch = computed(() => {
    const prefix = this.keyPrefix();
    const typed = (this.keyInput()?.value() ?? '').trim();
    return prefix !== null && typed.length > 0 && !typed.startsWith(prefix);
  });
  /** Retention of what the selected provider receives, to word what the student consents to. */
  protected readonly retentionClass = computed(() => this.facade.retentionOf(this.provider()));
  protected readonly providerLabel = computed(() => this.facade.labelOf(this.provider()));
  /** Courses of the student where no key can be used, with the reason they give. */
  protected readonly coursesWithoutByok = computed(
    () => this.facade.courses().filter(course => course.byokAvailable === false).length,
  );
  protected readonly canSave = computed(
    () =>
      this.consentAccepted() &&
      this.hasKey() &&
      !this.prefixMismatch() &&
      !this.busy() &&
      this.provider() !== '' &&
      this.replaceable(),
  );
  protected readonly canTest = computed(
    () =>
      (this.hasKey() || this.storedKey() !== undefined) &&
      !this.busy() &&
      this.provider() !== '' &&
      this.replaceable(),
  );
  protected readonly deleteLabel = computed(() => this.facade.labelOf(this.deleteTarget()));
  protected readonly labelOf = (provider: string): string => this.facade.labelOf(provider);

  /** With one provider admitted there is nothing for a backup key to be of. */
  protected readonly singleProvider = computed(() => this.facade.offeredProviders().length === 1);

  /** Provider whose drawer closes once its key is gone; a failed delete leaves the drawer open. */
  private readonly closingAfterDelete = signal('');

  constructor() {
    effect(() => {
      const provider = this.closingAfterDelete();
      if (provider === '' || this.facade.busy() !== null) return;
      this.closingAfterDelete.set('');
      if (this.facade.keyOf(provider) === undefined) this.closeDrawer();
    });
    this.facade.load();
    this.facade.loadCourses();
  }

  ngOnDestroy(): void {
    this.clearKey();
  }

  protected setMode(mode: ViewMode): void {
    this.mode.set(mode);
    persistViewMode(VIEW_KEY, mode);
  }

  protected setFilter(filter: string): void {
    this.filter.set(filter === 'connected' || filter === 'idle' ? filter : 'all');
  }

  /** Opens the drawer of a provider: the device login for ChatGPT, the key form for the rest. */
  protected openProvider(provider: string): void {
    this.consentAccepted.set(false);
    if (provider !== CHATGPT_CODEX_PROVIDER) this.selectProvider(provider);
    this.drawer.set(provider);
  }

  protected closeDrawer(): void {
    this.clearKey();
    this.consentAccepted.set(false);
    this.codexLogin.cancel();
    this.drawer.set('');
  }

  protected save(): void {
    if (!this.canSave()) return;
    this.facade.save(this.provider(), this.keyInput()?.value() ?? '', this.consentAccepted());
    this.clearKey();
  }

  protected test(): void {
    if (!this.canTest()) return;
    this.facade.test(this.provider(), this.keyInput()?.value() ?? '');
    this.clearKey();
  }

  protected promote(provider: string): void {
    const rest = this.facade.keys().filter(key => key.provider !== provider);
    this.facade.reorder([provider, ...rest.map(key => key.provider)]);
  }

  protected courseCount(provider: string): number {
    return this.facade
      .courses()
      .filter(course => course.levels.some(level => level.provider === provider)).length;
  }

  protected askDelete(provider: string): void {
    this.deleteTarget.set(provider);
  }

  protected confirmDelete(): void {
    const provider = this.deleteTarget();
    this.facade.remove(provider);
    this.deleteTarget.set('');
    this.closingAfterDelete.set(provider);
  }

  private selectProvider(provider: string): void {
    this.provider.set(provider);
    // The consent tells what a provider does with the data, so it is given again per provider.
    this.consentAccepted.set(false);
    this.clearKey();
  }

  private clearKey(): void {
    this.keyInput()?.value.set('');
  }
}
