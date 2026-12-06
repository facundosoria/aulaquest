import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCodeBlock,
  GenericCombobox,
  GenericComboboxOption,
  GenericPagination,
  GenericDateField,
  GenericDisclosure,
  GenericDrawer,
  GenericInput,
  GenericSegmented,
  GenericSelect,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { LocalDateTimePipe } from '../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import {
  commandForPlatform,
  hasShortCommandForPlatform,
  TEACHER_GIT_DEVICE_LABEL_MAX_LENGTH,
  type TeacherGitAccessMode,
  type TeacherGitAuthorization,
  type TeacherGitAuthorizationRequest,
  type TeacherGitCommandPlatform,
  type TeacherGitExpirationSelection,
} from '../../data-access/teacher-git-authorization.models';
import type { GitCredentialGroup } from '../../../../profile/data-access/git-credentials.models';
import { GROUP_PICKER_NONE } from '../../../../profile/ui/git-credentials/git-group-picker.component';

type AuthorizationStatus = 'active' | 'expired';

/** Expiration choices shown in the drawer; `DAYS` values are contract literals. */
type ExpirationPreset = '7' | '15' | '30' | '90' | '180' | 'custom' | 'never';

/** How often the status crosses from active to expired without waiting for another input. */
const EXPIRY_CLOCK_INTERVAL_MS = 1_000;
/** Search is typed freely; the server is asked once the person pauses. */
const GROUP_SEARCH_DEBOUNCE_MS = 300;

/** Today's local calendar date as `yyyy-mm-dd`, never shifted through UTC. */
const localTodayIso = (): string => {
  const today = new Date();
  const month = String(today.getMonth() + 1).padStart(2, '0');
  const day = String(today.getDate()).padStart(2, '0');
  return `${today.getFullYear()}-${month}-${day}`;
};

/** The browser's resolved IANA zone; it is displayed and sent with a custom date. */
const browserTimeZone = (): string => {
  try {
    return Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC';
  } catch {
    return 'UTC';
  }
};

/**
 * Drawer that lets a teacher clone the challenge repository on their own computer.
 * It only presents the server-provided command: it never builds a URL or a script.
 */
@Component({
  selector: 'app-git-local-clone',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCodeBlock,
    GenericCombobox,
    GenericPagination,
    GenericDateField,
    GenericDisclosure,
    GenericDrawer,
    GenericInput,
    GenericSegmented,
    GenericSelect,
    LocalDateTimePipe,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './git-local-clone.component.html',
  styleUrl: './git-local-clone.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GitLocalCloneComponent {
  readonly open = input(false);
  readonly ready = input(false);
  readonly canWrite = input(false);
  readonly authorization = input<TeacherGitAuthorization | null>(null);
  readonly loading = input(false);
  readonly error = input<string | null>(null);
  /**
   * Identity of the organization, the challenge and the signed-in person. When any of
   * them changes, the drawer starts clean instead of reusing a one-use command from
   * the previous context.
   */
  readonly contextKey = input('');

  /** Current server page of own groups and the search query, owned by the caller. */
  readonly groups = input<readonly GitCredentialGroup[]>([]);
  readonly groupsTotal = input(0);
  readonly groupsPage = input(0);
  readonly groupsPageSize = input(6);
  readonly groupsLoading = input(false);
  readonly groupsLoadedQuery = input('');
  readonly groupsError = input<string | null>(null);
  /** Id returned by a successful group creation; the drawer selects it. */
  readonly createdGroupId = input<string | null>(null);
  readonly groupCreating = input(false);
  readonly groupCreateError = input<string | null>(null);

  readonly generate = output<TeacherGitAuthorizationRequest>();
  readonly closed = output<void>();
  readonly retry = output<void>();
  readonly regenerate = output<void>();
  readonly groupQueryChange = output<string>();
  readonly groupPageChange = output<number>();
  readonly createGroup = output<string>();
  readonly retryGroups = output<void>();
  /** The person retried or chose a group explicitly after a failed creation. */
  readonly groupChoiceMade = output<void>();

  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);

  readonly deviceLabel = signal('');
  readonly platform = signal<TeacherGitCommandPlatform>('windows');
  readonly accessMode = signal<TeacherGitAccessMode>('READ_WRITE');
  /** Selected group (`GROUP_PICKER_NONE` when ungrouped). */
  readonly groupValue = signal<string>(GROUP_PICKER_NONE);
  readonly groupSelectedName = signal<string | null>(null);
  readonly groupQuery = signal('');
  readonly expirationMode = signal<ExpirationPreset>('180');
  readonly customDate = signal('');
  readonly newGroupName = signal('');
  readonly timeZone = browserTimeZone();
  readonly todayIso = localTodayIso();
  readonly groupPickerNone = GROUP_PICKER_NONE;
  readonly groupPicker = viewChild<GenericCombobox>('groupPicker');
  readonly createGroupOption = '__create_group';
  readonly groupOptions = computed<GenericComboboxOption[]>(() => {
    const query = this.groupQuery().trim();
    const groups = this.groups();
    const options: GenericComboboxOption[] = [
      { value: GROUP_PICKER_NONE, label: this.i18n.t('profile.gitCredentials.group.none') },
    ];
    const selected = this.groupValue();
    if (
      selected !== GROUP_PICKER_NONE &&
      !groups.some(group => group.groupId === selected) &&
      this.groupSelectedName()
    ) {
      options.push({ value: selected, label: this.groupSelectedName() ?? '' });
    }
    options.push(...groups.map(group => ({ value: group.groupId, label: group.name })));
    if (
      query &&
      query.length <= 80 &&
      !this.groupsLoading() &&
      !this.groupsError() &&
      this.groupsLoadedQuery().trim() === query &&
      this.groupsTotal() <= this.groupsPageSize() &&
      !groups.some(group => group.name.toLocaleLowerCase() === query.toLocaleLowerCase())
    ) {
      options.push({
        value: this.createGroupOption,
        label: `${this.i18n.t('profile.gitCredentials.groups.create')} «${query}»`,
      });
    }
    return options;
  });
  readonly deviceLabelMaxLength = TEACHER_GIT_DEVICE_LABEL_MAX_LENGTH;
  readonly commandTopics = [
    'shell',
    'dependencies',
    'destination',
    'environment',
    'exchange',
    'credentials',
    'clone',
    'configure',
    'cleanup',
  ] as const;

  /** Ticks so an authorization that expires while the drawer is open stops looking usable. */
  private readonly now = signal(Date.now());
  private groupSearchTimer: ReturnType<typeof setTimeout> | null = null;

  readonly canCreateGroup = computed(() => {
    const name = this.newGroupName().trim();
    return name.length > 0 && name.length <= 80 && !this.groupCreating();
  });

  constructor() {
    effect(onCleanup => {
      if (!this.open() || !this.authorization()) {
        return;
      }
      this.now.set(Date.now());
      const timer = setInterval(() => this.now.set(Date.now()), EXPIRY_CLOCK_INTERVAL_MS);
      onCleanup(() => clearInterval(timer));
    });
    this.destroyRef.onDestroy(() => {
      if (this.groupSearchTimer !== null) {
        clearTimeout(this.groupSearchTimer);
      }
    });
  }

  private readonly watchGroupSearch = effect(() => {
    const picker = this.groupPicker();
    const query = picker?.query();
    if (picker?.open() && query !== undefined && query !== this.groupQuery()) {
      untracked(() => this.setGroupQuery(query));
    }
  });

  private readonly resetOnContextChange = effect(() => {
    this.contextKey();
    this.deviceLabel.set('');
    this.platform.set('windows');
    this.accessMode.set('READ_WRITE');
    this.groupValue.set(GROUP_PICKER_NONE);
    this.groupQuery.set('');
    this.expirationMode.set('180');
    this.customDate.set('');
    this.newGroupName.set('');
  });

  /** A group created from this drawer's inline form becomes the visible selection at once. */
  private readonly selectCreatedGroup = effect(() => {
    const id = this.createdGroupId();
    if (!id) {
      return;
    }
    untracked(() => {
      this.groupValue.set(id);
      const fromList = this.groups().find(group => group.groupId === id)?.name ?? null;
      this.groupSelectedName.set(fromList ?? (this.newGroupName().trim() || null));
      this.newGroupName.set('');
    });
  });

  readonly accessModeOptions = computed(() => {
    this.i18n.lang();
    return [
      { value: 'READ_ONLY', label: this.i18n.t('profile.gitCredentials.mode.readOnly') },
      { value: 'READ_WRITE', label: this.i18n.t('profile.gitCredentials.mode.readWrite') },
    ];
  });

  readonly expirationOptions = computed(() => {
    this.i18n.lang();
    return [
      { value: '7', label: this.i18n.t('profile.gitCredentials.expiration.presets.d7') },
      { value: '15', label: this.i18n.t('profile.gitCredentials.expiration.presets.d15') },
      { value: '30', label: this.i18n.t('profile.gitCredentials.expiration.presets.d30') },
      { value: '90', label: this.i18n.t('profile.gitCredentials.expiration.presets.d90') },
      { value: '180', label: this.i18n.t('profile.gitCredentials.expiration.presets.d180') },
      { value: 'custom', label: this.i18n.t('profile.gitCredentials.expiration.custom') },
      { value: 'never', label: this.i18n.t('profile.gitCredentials.expiration.never') },
    ];
  });

  readonly isCustomExpiration = computed(() => this.expirationMode() === 'custom');
  readonly dateLocale = computed(() => (this.i18n.lang() === 'es' ? 'es-AR' : this.i18n.lang()));
  readonly dateHint = computed(() => {
    this.i18n.lang();
    return `${this.i18n.t('profile.gitCredentials.expiration.dateHint')} ${this.i18n.t(
      'profile.gitCredentials.expiration.timeZone',
      { zone: this.timeZone },
    )}`;
  });
  readonly customDateError = computed(() => {
    if (!this.isCustomExpiration()) {
      return '';
    }
    const date = this.customDate();
    if (!date) {
      return this.i18n.t('profile.gitCredentials.expiration.invalidDate');
    }
    return date < this.todayIso ? this.i18n.t('profile.gitCredentials.expiration.invalidDate') : '';
  });
  readonly expirationValid = computed(
    () => !this.isCustomExpiration() || this.customDateError() === '',
  );

  readonly expirationHint = computed(() => {
    const mode = this.expirationMode();
    if (mode === 'custom') {
      return this.i18n.t('profile.gitCredentials.expiration.dateHint');
    }
    if (mode === 'never') {
      return this.i18n.t('profile.gitCredentials.expiration.neverHint');
    }
    return this.i18n.t('profile.gitCredentials.expiration.daysHint');
  });

  /** Windows and Linux/macOS are the two commands the backend publishes, like the launch screen. */
  readonly options = computed(() => {
    this.i18n.lang();
    return [
      { value: 'windows', label: this.i18n.t('gitLocalClone.windows') },
      { value: 'bash', label: this.i18n.t('gitLocalClone.bash') },
    ];
  });

  /** The server only hands out a command once the environment is ready and writing is allowed. */
  readonly available = computed(() => this.ready() && this.canWrite());
  readonly canGenerate = computed(() => {
    const length = this.deviceLabel().trim().length;
    return (
      this.available() &&
      !this.loading() &&
      !this.groupCreating() &&
      !this.groupCreateError() &&
      this.expirationValid() &&
      length > 0 &&
      length <= TEACHER_GIT_DEVICE_LABEL_MAX_LENGTH
    );
  });

  private readonly shortCommand = computed(() => {
    const authorization = this.authorization();
    return authorization ? commandForPlatform(authorization, this.platform(), true) : null;
  });

  private readonly fullCommand = computed(() => {
    const authorization = this.authorization();
    return authorization ? commandForPlatform(authorization, this.platform(), false) : null;
  });

  /** True when the server published a one-line command for the chosen platform. */
  readonly hasShortCommand = computed(() => {
    const authorization = this.authorization();
    return Boolean(authorization && hasShortCommandForPlatform(authorization, this.platform()));
  });

  /** The quick command leads; the full script only replaces it when there is no short one. */
  readonly primaryCommand = computed(() => this.shortCommand() ?? this.fullCommand());

  /** The full script, shown folded under the quick command so it never competes with it. */
  readonly collapsedCommand = computed(() => (this.hasShortCommand() ? this.fullCommand() : null));

  /** Returns server-provided command lines that support each explanation point. */
  commandEvidence(topic: string): string {
    const command = this.fullCommand() ?? '';
    const patterns: Record<string, RegExp> = {
      shell: /ProgressPreference|VerbosePreference|set -e|set -u/i,
      dependencies: /git-credential-manager|git --version|command -v|Get-Command|which git/i,
      destination: /folder|directory|mkdir|Test-Path|exists/i,
      environment: /GIT_|env:|Environment|unset|Remove-Item Env/i,
      exchange: /bootstrap|exchange|Invoke-RestMethod|curl|https?/i,
      credentials: /credential|bearer|token|password/i,
      clone: /git clone/i,
      configure: /git config|\.git\/config/i,
      cleanup: /finally|cleanup|clear|unset|Remove-Item/i,
    };
    const pattern = patterns[topic];
    if (!pattern) {
      return '';
    }
    return command
      .split(/\r?\n/)
      .flatMap(line => this.relevantCommandFragments(line, pattern))
      .slice(0, 2)
      .join('\n');
  }

  private relevantCommandFragments(line: string, pattern: RegExp): string[] {
    const source = line.trim();
    if (!source) {
      return [];
    }
    return source
      .split(/(?<=;)|(?<=&&)|(?<=\|\|)/)
      .map(fragment => fragment.trim())
      .filter(fragment => pattern.test(fragment))
      .map(fragment => {
        if (fragment.length <= 220) {
          return fragment;
        }
        const match = fragment.match(pattern);
        const matchStart = match?.index ?? 0;
        const start = Math.max(0, matchStart - 70);
        const end = Math.min(fragment.length, matchStart + 150);
        return `${start > 0 ? '…' : ''}${fragment.slice(start, end)}${end < fragment.length ? '…' : ''}`;
      });
  }

  /** Explained when the server has no short command and the full script takes its place. */
  readonly usesFullCommandAsPrimary = computed(
    () => this.primaryCommand() !== null && !this.hasShortCommand(),
  );

  /** The folder the server says the repository goes to; never derived from the clone URL. */
  readonly folder = computed(() => {
    const authorization = this.authorization();
    const name = authorization?.folderName?.trim() ?? '';
    const slug = authorization?.folderSlug?.trim() ?? '';
    if (name && slug && name !== slug) {
      return `${name} (${slug})`;
    }
    return name || slug || null;
  });

  /** The language tag of the code block, so the kit labels the snippet correctly. */
  readonly commandLanguage = computed(() =>
    this.platform() === 'windows' ? 'powershell' : 'bash',
  );

  /** A malformed or missing expiry is shown as expired, so it never looks usable. */
  readonly authorizationStatus = computed<AuthorizationStatus>(() => {
    const expiresAt = this.authorization()?.expiresAt;
    if (!expiresAt) {
      return 'expired';
    }
    const timestamp = Date.parse(expiresAt);
    return Number.isFinite(timestamp) && timestamp > this.now() ? 'active' : 'expired';
  });

  /** Only a live, readable command can be copied; an expired one must be regenerated first. */
  readonly canCopy = computed(
    () => this.authorizationStatus() === 'active' && this.primaryCommand() !== null,
  );

  /** Regenerating needs the same ready environment and write grant as generating. */
  readonly canRegenerate = computed(
    () =>
      this.authorizationStatus() === 'expired' &&
      this.available() &&
      !this.loading() &&
      this.authorization() !== null,
  );

  readonly statusTone = computed<'success' | 'gold'>(() =>
    this.authorizationStatus() === 'active' ? 'success' : 'gold',
  );

  readonly statusLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`gitLocalClone.status.${this.authorizationStatus()}`);
  });

  setDeviceLabel(value: string): void {
    this.deviceLabel.set(value);
  }

  setPlatform(value: string): void {
    this.platform.set(value === 'bash' ? 'bash' : 'windows');
  }

  setAccessMode(value: string): void {
    this.accessMode.set(value === 'READ_ONLY' ? 'READ_ONLY' : 'READ_WRITE');
  }

  setExpirationMode(value: string): void {
    const allowed: readonly ExpirationPreset[] = ['7', '15', '30', '90', '180', 'custom', 'never'];
    if ((allowed as readonly string[]).includes(value)) {
      this.expirationMode.set(value as ExpirationPreset);
    }
    // The custom date is required once chosen: it starts on today (its minimum), still editable.
    if (value === 'custom' && !this.customDate()) {
      this.customDate.set(this.todayIso);
    }
  }

  setCustomDate(value: string): void {
    this.customDate.set(value);
  }

  setGroupValue(value: string): void {
    if (value === this.createGroupOption) {
      this.newGroupName.set(this.groupQuery().trim());
      this.submitGroup();
      this.groupPicker()?.value.set(this.groupValue());
      return;
    }
    this.groupValue.set(value);
    this.groupSelectedName.set(
      value === GROUP_PICKER_NONE
        ? null
        : (this.groups().find(group => group.groupId === value)?.name ?? null),
    );
    this.groupChoiceMade.emit();
  }

  /** Waits for a pause in typing, then asks the owner for the matching server page. */
  setGroupQuery(value: string): void {
    this.groupQuery.set(value);
    this.groupPageChange.emit(0);
    if (this.groupSearchTimer !== null) {
      clearTimeout(this.groupSearchTimer);
    }
    this.groupSearchTimer = setTimeout(() => {
      this.groupSearchTimer = null;
      this.groupQueryChange.emit(this.groupQuery());
    }, GROUP_SEARCH_DEBOUNCE_MS);
  }

  setGroupPage(page: number): void {
    if (page >= 0) {
      this.groupPageChange.emit(page);
    }
  }

  /** Creates the typed group explicitly; it never issues a credential by itself. */
  submitGroup(event?: Event): void {
    event?.preventDefault();
    if (!this.canCreateGroup()) {
      return;
    }
    this.createGroup.emit(this.newGroupName().trim());
  }

  private expirationSelection(): TeacherGitExpirationSelection | null {
    const mode = this.expirationMode();
    if (mode === 'never') {
      return { mode: 'NEVER' };
    }
    if (mode === 'custom') {
      const expiresOn = this.customDate();
      if (!expiresOn || expiresOn < this.todayIso) {
        return null;
      }
      return { mode: 'DATE', expiresOn, timeZone: this.timeZone };
    }
    return { mode: 'DAYS', days: Number(mode) as 7 | 15 | 30 | 90 | 180 };
  }

  onSubmit(event: Event): void {
    event.preventDefault();
    const label = this.deviceLabel().trim();
    if (!label || label.length > TEACHER_GIT_DEVICE_LABEL_MAX_LENGTH || !this.canGenerate()) {
      return;
    }
    const expiration = this.expirationSelection();
    if (!expiration) {
      return;
    }
    const groupValue = this.groupValue();
    this.generate.emit({
      deviceLabel: label,
      groupId: groupValue === GROUP_PICKER_NONE ? null : groupValue,
      accessMode: this.accessMode(),
      expiration,
    });
  }

  regenerateCommand(): void {
    if (!this.canRegenerate()) {
      return;
    }
    this.regenerate.emit();
  }

  onOpenChange(open: boolean): void {
    if (!open) {
      this.closed.emit();
    }
  }
}
