import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  DOCUMENT,
  effect,
  ElementRef,
  inject,
  Injector,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, ParamMap, Router } from '@angular/router';
import { skip } from 'rxjs';
import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericConfirmModal,
  GenericEmptyState,
  GenericSkeleton,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
  GenericTabItem,
  GenericTabs,
} from '@2026-p4-fe/ui';

import { environment } from '../../../../../environments/environment';

import { overlayTrigger } from '../../../../core/a11y/overlay-focus.directive';
import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { ApiError } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import {
  AgentToken,
  AgentTokenStatus,
  CreateAgentTokenRequest,
  CreatedAgentToken,
} from '../../data-access/agent-access.models';
import { AgentAccessService } from '../../data-access/agent-access.service';
import {
  AgentClientId,
  AgentOs,
  DEFAULT_AGENT_CLIENT,
  detectAgentOs,
  isAgentClientId,
  isAgentOs,
} from '../../data-access/agent-connect.data';
import { TotpApi } from '../../data-access/totp.api';
import { AgentConnectPanelComponent } from '../../ui/agent-connect-panel/agent-connect-panel.component';
import { agentScopeBadge } from '../../ui/agent-scope-badge';
import { AgentTokenDialogComponent } from '../../ui/agent-token-dialog/agent-token-dialog.component';
import { AgentToolCatalogComponent } from '../../ui/agent-tool-catalog/agent-tool-catalog.component';

/** Back to the security tab of the profile, where the entry card lives. */
export const AGENT_ACCESS_RETURN_URL = '/profile?tab=security';

/** Error slug of the create call to the dialog text. */
const CREATE_ERRORS: Record<string, string> = {
  'invalid-password': 'profile.agentAccess.errors.invalidPassword',
  'invalid-code': 'profile.agentAccess.errors.invalidCode',
  'too-many-attempts': 'profile.agentAccess.errors.tooManyAttempts',
  'agent-account-ineligible': 'profile.agentAccess.errors.ineligible',
  conflict: 'profile.agentAccess.errors.limit',
};

/** Tabs the `?tab=` query can select; the first one is the default. */
export const AGENT_ACCESS_TABS = ['tokens', 'connect', 'tools'] as const;
export type AgentAccessTab = (typeof AGENT_ACCESS_TABS)[number];

function isAgentAccessTab(value: unknown): value is AgentAccessTab {
  return typeof value === 'string' && (AGENT_ACCESS_TABS as readonly string[]).includes(value);
}

/** The part of the query this page owns. */
interface ShownQuery {
  readonly tab: string | null;
  readonly os: string | null;
  readonly client: string | null;
}

function queryKey(query: ShownQuery | ParamMap): string {
  const read = (name: keyof ShownQuery): string | null =>
    'get' in query ? query.get(name) : query[name];
  return [read('tab'), read('os'), read('client')].join('|');
}

const STATUS_TONES: Record<AgentTokenStatus, 'success' | 'secondary' | 'danger'> = {
  ACTIVE: 'success',
  EXPIRED: 'secondary',
  REVOKED: 'danger',
};

/**
 * The professor's access tokens for AI agents (MCP): create, list and revoke them, the steps to
 * connect a client and the catalog of tools the agent gets. The tab, and on "connect" the system
 * and the client, live in the query (`?tab=connect&os=linux&client=codex`).
 */
@Component({
  selector: 'app-agent-access-page',
  standalone: true,
  imports: [
    AgentConnectPanelComponent,
    AgentTokenDialogComponent,
    AgentToolCatalogComponent,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericConfirmModal,
    GenericEmptyState,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    GenericTabs,
    PageComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './agent-access-page.component.html',
  styleUrl: './agent-access-page.component.css',
})
export class AgentAccessPageComponent {
  private readonly service = inject(AgentAccessService);
  private readonly totp = inject(TotpApi);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  private readonly router = inject(Router);
  private readonly document = inject(DOCUMENT);
  private readonly injector = inject(Injector);
  private readonly route = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);

  /** Stays mounted while the rows change, so focus has somewhere to go when a button leaves. */
  private readonly list = viewChild<ElementRef<HTMLElement>>('list');
  /** The revoke button that opened the confirmation, to return focus to it after a failure. */
  private opener: HTMLElement | null = null;

  protected readonly tokensResource = this.service.tokensResource();
  private readonly totpStatus = this.totp.statusResource();

  protected readonly backTree = computed(() => this.router.parseUrl(AGENT_ACCESS_RETURN_URL));
  protected readonly serverUrl = environment.agentMcpServerUrl;

  protected readonly tab = signal<AgentAccessTab>('tokens');
  protected readonly os = signal<AgentOs>('linux');
  protected readonly client = signal<AgentClientId>(DEFAULT_AGENT_CLIENT);

  protected readonly tabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    return AGENT_ACCESS_TABS.map(id => ({
      id,
      label: this.i18n.t(`profile.agentAccess.tabs.${id}`),
    }));
  });
  protected readonly tones = STATUS_TONES;

  protected readonly tokens = computed(() =>
    this.tokensResource.hasValue() ? (this.tokensResource.value() ?? []) : [],
  );
  /** `null` until the status is known; the dialog then offers the code as optional. */
  protected readonly totpActive = computed(() =>
    this.totpStatus.hasValue() ? (this.totpStatus.value()?.enabled ?? null) : null,
  );

  protected readonly dialogOpen = signal(false);
  protected readonly creating = signal(false);
  protected readonly createError = signal<string | null>(null);
  /** The secret, in memory only and only while the show-once panel is open. */
  protected readonly created = signal<CreatedAgentToken | null>(null);

  protected readonly revokeTarget = signal<AgentToken | null>(null);
  protected readonly revokeOpen = signal(false);
  protected readonly revoking = signal(false);

  private readonly headers = {
    name: this.i18n.translate('profile.agentAccess.columns.name'),
    client: this.i18n.translate('profile.agentAccess.columns.client'),
    scopes: this.i18n.translate('profile.agentAccess.columns.scopes'),
    status: this.i18n.translate('profile.agentAccess.columns.status'),
    lastUsed: this.i18n.translate('profile.agentAccess.columns.lastUsed'),
    expires: this.i18n.translate('profile.agentAccess.columns.expires'),
    actions: this.i18n.translate('profile.agentAccess.columns.actions'),
  };

  protected readonly columns = computed<GenericTableColumn[]>(() => [
    { key: 'name', header: this.headers.name(), sortable: true },
    { key: 'client', header: this.headers.client() },
    { key: 'scopes', header: this.headers.scopes() },
    { key: 'status', header: this.headers.status(), sortable: true },
    { key: 'lastUsed', header: this.headers.lastUsed(), sortable: true },
    { key: 'expires', header: this.headers.expires(), sortable: true },
    { key: 'action', header: this.headers.actions(), align: 'right' as const },
  ]);

  protected readonly rows = computed<GenericTableRow[]>(() =>
    this.tokens().map(token => ({
      id: token.id,
      name: `${token.name} · …${token.tokenHint}`,
      client: token.clientId,
      // Text the table search matches; the cell shows one badge per scope.
      scopes: token.scopes.map(scope => this.scopeLabel(scope)).join(', '),
      status: token.status,
      statusLabel: this.i18n.t(`profile.agentAccess.status.${token.status}`),
      statusTone: STATUS_TONES[token.status],
      lastUsed: token.lastUsedAt ?? '',
      lastUsedLabel: token.lastUsedAt
        ? this.format.dateTime(token.lastUsedAt)
        : this.i18n.t('profile.agentAccess.neverUsed'),
      expires: token.expiresAt,
      expiresLabel: this.format.dateTime(token.expiresAt),
      revocable: token.status === 'ACTIVE',
      action: '',
    })),
  );

  /** One badge per scope of each token, by token id (table rows only hold plain values). */
  protected readonly scopeBadges = computed(
    () =>
      new Map(
        this.tokens().map(token => [
          token.id,
          token.scopes.map(scope => {
            const badge = agentScopeBadge(scope);
            return {
              scope,
              label: this.scopeLabel(scope),
              tone: badge?.tone ?? ('neutral' as const),
              appearance: badge?.appearance ?? ('outline' as const),
            };
          }),
        ]),
      ),
  );

  protected readonly revokeMessage = computed(() =>
    this.i18n.t('profile.agentAccess.revoke.message', { name: this.revokeTarget()?.name ?? '' }),
  );

  constructor() {
    // The system the visitor is on, until the query or the person picks another one.
    this.os.set(detectAgentOs(this.document.defaultView?.navigator.platform));
    const initial = this.route.snapshot.queryParamMap;
    this.followQuery(initial);
    this.requestedQuery = queryKey(initial);
    // Already on the page, a link that only changes the query reuses it: follow what it asks for,
    // and put the URL back on what is shown when it asked for something unknown.
    this.route.queryParamMap
      .pipe(skip(1), takeUntilDestroyed(this.destroyRef))
      .subscribe(params => {
        this.followQuery(params);
        if (queryKey(params) !== queryKey(this.shownQuery())) this.writeQuery();
      });
    // Keep the URL on what is shown. It is compared with the last query this page asked for, not
    // with the current URL, which lags behind while an earlier navigation is still running.
    effect(() => {
      if (queryKey(this.shownQuery()) !== this.requestedQuery) untracked(() => this.writeQuery());
    });
  }

  protected selectTab(id: string): void {
    if (isAgentAccessTab(id)) this.tab.set(id);
  }

  protected openCreate(): void {
    this.createError.set(null);
    this.created.set(null);
    this.dialogOpen.set(true);
  }

  protected create(request: CreateAgentTokenRequest): void {
    if (this.creating()) return;
    this.createError.set(null);
    this.creating.set(true);
    this.service.create(request).subscribe({
      next: token => {
        this.creating.set(false);
        this.created.set(token);
        this.tokensResource.reload();
      },
      error: (error: unknown) => {
        this.creating.set(false);
        this.createError.set(this.messageOf(error));
      },
    });
  }

  /** Closes the dialog and drops the secret. */
  protected closeDialog(): void {
    this.dialogOpen.set(false);
    this.created.set(null);
    this.createError.set(null);
  }

  protected askRevoke(id: unknown): void {
    const token = this.tokens().find(item => item.id === id && item.status === 'ACTIVE');
    if (!token || this.revoking()) return;
    this.opener = overlayTrigger(this.document);
    this.revokeTarget.set(token);
    this.revokeOpen.set(true);
  }

  protected cancelRevoke(): void {
    if (this.revoking()) return;
    this.revokeOpen.set(false);
    this.revokeTarget.set(null);
    this.opener = null;
  }

  protected confirmRevoke(): void {
    const target = this.revokeTarget();
    if (!target || this.revoking()) return;
    this.revoking.set(true);
    // The revoke buttons are disabled while the request runs and the revoked one then leaves the
    // row, so focus would drop to <body>: it moves to the list now and stays there on success.
    this.focusAfterRender(null);
    this.service.revoke(target.id).subscribe({
      next: () => {
        this.revoking.set(false);
        this.revokeOpen.set(false);
        this.revokeTarget.set(null);
        this.opener = null;
        this.tokensResource.reload();
        this.toast.success(this.i18n.t('profile.agentAccess.revoke.done'));
      },
      error: () => {
        this.revoking.set(false);
        this.revokeOpen.set(false);
        this.revokeTarget.set(null);
        this.tokensResource.reload();
        this.focusAfterRender(this.opener);
        this.opener = null;
        this.toast.error(
          this.i18n.t('profile.agentAccess.revoke.errorTitle'),
          this.i18n.t('profile.agentAccess.revoke.errorText'),
        );
      },
    });
  }

  /** Focuses `control` when it is still on the page and enabled, otherwise the list. */
  private focusAfterRender(control: HTMLElement | null): void {
    afterNextRender(
      () => {
        if (control?.isConnected && !control.matches(':disabled')) control.focus();
        else this.list()?.nativeElement.focus();
      },
      { injector: this.injector },
    );
  }

  /** The query that describes what is shown; `os` and `client` only mean something on "connect". */
  private readonly shownQuery = computed<ShownQuery>(() => {
    const connect = this.tab() === 'connect';
    return {
      tab: this.tab(),
      os: connect ? this.os() : null,
      client: connect ? this.client() : null,
    };
  });

  /** Last query written to the URL by this page (or found there on arrival). */
  private requestedQuery = '';

  private writeQuery(): void {
    const wanted = this.shownQuery();
    this.requestedQuery = queryKey(wanted);
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: wanted,
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  private followQuery(params: ParamMap): void {
    const tab = params.get('tab');
    const os = params.get('os');
    const client = params.get('client');
    if (isAgentAccessTab(tab)) this.tab.set(tab);
    if (isAgentOs(os)) this.os.set(os);
    if (isAgentClientId(client)) this.client.set(client);
  }

  /** The readable name of a scope ("Lectura"), or the scope itself when it has none. */
  private scopeLabel(scope: string): string {
    const badge = agentScopeBadge(scope);
    return badge ? this.i18n.t(badge.labelKey) : scope;
  }

  private messageOf(error: unknown): string {
    const slug =
      error instanceof ApiError ? (error.slug ?? error.problem.type?.split('/').pop()) : null;
    return this.i18n.t(
      (slug ? CREATE_ERRORS[slug] : undefined) ?? 'profile.agentAccess.errors.unknown',
    );
  }
}
