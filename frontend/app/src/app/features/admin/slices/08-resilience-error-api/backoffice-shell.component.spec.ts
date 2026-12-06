import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { BreadcrumbService } from '../../../../core/layout/breadcrumb/breadcrumb.service';
import { matchScreen } from '../../../../core/layout/navigation/backoffice-catalog';
import { Role } from '../../../../core/models/auth.model';
import { Capability, PermissionsService } from '../../../../core/services/permissions.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';

import { AdminCourseCatalogService } from '../../data-access/admin-course-catalog.service';
import { IngestionSourceOverview } from '../06-ingestion-monitor/data-access/ingestion-monitor.model';
import {
  overview,
  sourceOverview,
} from '../06-ingestion-monitor/testing/ingestion-monitor.testing';
import { BackofficeShellComponent } from './backoffice-shell.component';
import { AdminErrorNotificationService } from './data-access/admin-error-notification.service';
import { createErrorApiFixture } from './data-access/error-api.fixtures';

@Component({ selector: 'app-dummy-screen', template: '' })
class DummyScreenComponent {}

/** Everything the shell needs, with the permission rules left to each test. */
function configure(providers: unknown[] = []): void {
  TestBed.resetTestingModule();
  TestBed.configureTestingModule({
    imports: [BackofficeShellComponent],
    providers: [
      provideRouter([{ path: '**', component: DummyScreenComponent }]),
      provideHttpClient(),
      provideHttpClientTesting(),
      provideSpanishI18n(),
      // The Backoffice groups are in the menu of the ADMIN session, which the trail reads.
      {
        provide: TokenStoreService,
        useValue: {
          roles: (): Role[] => ['ADMIN'],
          hasAnyRole: (): boolean => true,
          isAdmin: (): boolean => true,
          userId: signal<string | null>(null),
          organizationId: (): string => 'org-tup',
        },
      },
      ...(providers as never[]),
    ],
  });
}

const allowing = (allowed: readonly Capability[] | 'all'): unknown => ({
  provide: PermissionsService,
  useValue: { can: (c: Capability): boolean => allowed === 'all' || allowed.includes(c) },
});

/** Answers the health requests the shell makes for an ADMIN, so the app can become stable. */
async function answerHealth(
  shell: ComponentFixture<BackofficeShellComponent>,
  alerts: unknown[] = [],
  sources: IngestionSourceOverview[] = [],
  pendingRequests = 0,
): Promise<void> {
  const http = TestBed.inject(HttpTestingController);
  // The open alerts come from the paged route, one page of up to 100.
  http
    .match(req => req.url.includes('alerts'))
    .forEach(req =>
      req.flush({ content: alerts, page: 0, size: 100, totalElements: alerts.length }),
    );
  // The badge reads the same overview as the data monitor, so both count the same sources.
  http
    .match(req => req.url.includes('ingestion/overview'))
    .forEach(req => req.flush(overview(sources)));
  http
    .match(req => req.url.includes('whitelist/requests'))
    .forEach(req =>
      req.flush({ content: [], page: 0, size: 1, totalElements: pendingRequests, totalPages: 1 }),
    );
  await shell.whenStable();
  shell.detectChanges();
}

/** Renders the shell at a URL, with the health requests answered. */
async function renderAt(
  url: string,
  providers: unknown[],
  health: {
    alerts?: unknown[];
    sources?: IngestionSourceOverview[];
    pendingRequests?: number;
  } = {},
): Promise<{ shell: ComponentFixture<BackofficeShellComponent>; host: HTMLElement }> {
  configure(providers);
  await TestBed.inject(Router).navigateByUrl(url);
  const shell = TestBed.createComponent(BackofficeShellComponent);
  shell.detectChanges();
  await answerHealth(shell, health.alerts, health.sources, health.pendingRequests);
  return { shell, host: shell.nativeElement as HTMLElement };
}

/** The section links of the navigation tabs. */
const tabButtons = (host: HTMLElement): HTMLAnchorElement[] =>
  Array.from(host.querySelectorAll<HTMLAnchorElement>('generic-nav-tabs a.tpi-tab'));

/** Visible name of a tab, without its counter. */
function tabName(tab: HTMLElement): string {
  const copy = tab.cloneNode(true) as HTMLElement;
  copy.querySelector('.tpi-count')?.remove();
  return (copy.textContent ?? '').replace(/\s+/g, ' ').trim();
}

/** Names of the breadcrumb the top bar shows, from the shell section to the current screen. */
const trail = (_shell?: HTMLElement): string =>
  TestBed.inject(BreadcrumbService)
    .items()
    .map(crumb => crumb.label)
    .join(' / ');

describe('BackofficeShellComponent', () => {
  let fixture: ComponentFixture<BackofficeShellComponent>;

  beforeEach(() => {
    configure();
    fixture = TestBed.createComponent(BackofficeShellComponent);
  });

  it('places the notification center above the routed Backoffice screen', () => {
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const center = host.querySelector('app-admin-notification-center');
    const outlet = host.querySelector('router-outlet');

    expect(center).not.toBeNull();
    expect(outlet).not.toBeNull();
    expect(center?.compareDocumentPosition(outlet as Node)).toBe(Node.DOCUMENT_POSITION_FOLLOWING);
  });

  it('shows the message of an ErrorApi notification published by the interceptor', () => {
    const notificationService = TestBed.inject(AdminErrorNotificationService);
    notificationService.showError(createErrorApiFixture(409, 'El modelo no está aprobado'));

    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('El modelo no está aprobado');
  });

  describe('tabs', () => {
    it('offers the sections of the active group as tabs, with the current one selected', async () => {
      const { host } = await renderAt('/admin/users', [allowing('all')]);

      expect(host.querySelector('.group-label')).toBeNull();
      expect(tabButtons(host).map(tabName)).toEqual(['Usuarios', 'Solicitudes de acceso']);
      expect(
        host.querySelector('generic-nav-tabs nav.tpi-tabs')?.classList.contains('tpi-tabs-center'),
      ).toBe(true);
      const selected = tabButtons(host).filter(tab => tab.getAttribute('aria-current') === 'page');
      expect(selected.map(tabName)).toEqual(['Usuarios']);
    });

    it('shows no tabs on the overview, where no group is active', async () => {
      const { host } = await renderAt('/admin', [allowing('all')]);

      expect(host.querySelector('generic-nav-tabs')).toBeNull();
    });

    it('keeps the group of a screen that hangs from one of its sections, without the tabs', async () => {
      const { host } = await renderAt('/admin/llm/golden-set/launch', [allowing('all')]);

      expect(trail(host)).toContain('IA');
      expect(host.querySelector('generic-nav-tabs')).toBeNull();
    });

    it('shows the AI usage screens as the tabs of their own group, with no nested row', async () => {
      const { host } = await renderAt('/admin/ai-consumption', [allowing('all')]);

      expect(tabButtons(host).map(tabName)).toEqual([
        'Resumen',
        'Saldo por proveedor',
        'Funcionalidades',
        'Evolución del costo',
        'Consumo por curso',
        'Créditos',
        'Sistemas',
      ]);
      expect(host.querySelectorAll('generic-nav-tabs').length).toBe(1);
    });

    it('keeps one Calibración tab in the AI group, plus the evaluator base guide, without AI usage', async () => {
      const { host } = await renderAt('/admin/llm/providers', [allowing('all')]);

      expect(tabButtons(host).map(tabName)).toEqual([
        'Proveedores',
        'Funciones',
        'Calibración',
        'Guía base del evaluador',
        'Keys de alumnos',
      ]);
    });

    it('shows no tabs on a screen that hangs from a section, the crumb is the way back', async () => {
      const withTabs: string[] = [];
      for (const url of [
        '/admin/ai-consumption/domains/rag',
        '/admin/users/new',
        '/admin/users/7/role',
        '/admin/parameters/xp/history',
        '/admin/ingestion/T02',
      ]) {
        const { host } = await renderAt(url, [allowing('all')]);
        if (host.querySelector('generic-nav-tabs')) withTabs.push(url);
      }

      expect(withTabs).toEqual([]);
    });

    it('shows the tabs again on the section the detail hangs from', async () => {
      const { host } = await renderAt('/admin/ai-consumption/domains', [allowing('all')]);

      expect(host.querySelector('generic-nav-tabs')).not.toBeNull();
    });

    it('selects the summary only on its own route, not on the screens below it', async () => {
      const { host } = await renderAt('/admin/ai-consumption/providers', [allowing('all')]);

      const selected = tabButtons(host).filter(tab => tab.getAttribute('aria-current') === 'page');
      expect(selected.map(tabName)).toEqual(['Saldo por proveedor']);
    });

    it('shows a GESTOR only the account sections they manage, nothing ADMIN only', async () => {
      // GIVEN: the real permission rules, with a session whose only role is GESTOR
      const { host } = await renderAt('/admin/users', [
        {
          provide: TokenStoreService,
          useValue: {
            hasAnyRole: (allowed: Role[]): boolean => allowed.includes('GESTOR'),
            isAdmin: (): boolean => false,
            userId: signal<string | null>(null),
            organizationId: (): string => 'org-tup',
          },
        },
      ]);

      // THEN: no tab leads to a route the GESTOR cannot open
      expect(tabButtons(host).map(tabName)).toEqual(['Usuarios', 'Solicitudes de acceso']);
    });

    it('does not request health data for a user who cannot read it', () => {
      configure([allowing(['manageUsers'])]);
      const shell = TestBed.createComponent(BackofficeShellComponent);
      shell.detectChanges();

      TestBed.inject(HttpTestingController).expectNone(() => true);
    });

    it('reads the source freshness and the alerts for an organization ADMIN', () => {
      configure([
        {
          provide: TokenStoreService,
          useValue: {
            roles: (): Role[] => ['ADMIN'],
            hasAnyRole: (allowed: Role[]): boolean => allowed.includes('ADMIN'),
            isAdmin: (): boolean => true,
            userId: signal<string | null>(null),
            organizationId: (): string => 'org-tup',
          },
        },
      ]);
      const shell = TestBed.createComponent(BackofficeShellComponent);
      shell.detectChanges();

      const http = TestBed.inject(HttpTestingController);
      http.expectOne(request => request.url.includes('ingestion/overview')).flush(overview([]));
      http
        .expectOne(request => request.url.includes('alerts'))
        .flush({ content: [], page: 0, size: 100, totalElements: 0 });
    });

    it('shows the teacher panel on its own capability, without the governance sections', async () => {
      // The menu (and the breadcrumb built from it) only names the Backoffice to who can open it.
      const { host } = await renderAt('/admin/reports/teacher', [
        allowing(['openBackoffice', 'openTeacherPanel']),
      ]);

      // A lone section needs no tab to be chosen: the top bar breadcrumb already says where the user is.
      expect(tabButtons(host)).toEqual([]);
      expect(trail(host)).toBe('Monitoreo / Panel docente');
      expect(host.textContent).not.toContain('Alertas');
    });

    it('draws no tab bar when only one section of the group is left to the user', async () => {
      // The parameters need readParameters, so only the system settings are left. The survivor is
      // not the first section of its group, so the breadcrumb must pick it rather than the first.
      const { host } = await renderAt('/admin/settings', [
        allowing(['openBackoffice', 'openSystemSettings']),
      ]);

      expect(tabButtons(host)).toEqual([]);
      expect(host.querySelector('generic-nav-tabs')).toBeNull();
      expect(trail(host)).toBe('Configuración / Configuración del sistema');
    });

    it('keeps the tab bar for a group with several sections', async () => {
      const { host } = await renderAt('/admin/users', [allowing('all')]);

      expect(tabButtons(host).length).toBeGreaterThan(1);
    });

    it('draws the sections as named page navigation with real links, not as panel tabs', async () => {
      const { host } = await renderAt('/admin/alerts', [allowing('all')]);
      const nav = host.querySelector('generic-nav-tabs nav');

      expect(nav?.getAttribute('aria-label')).toBe('Secciones del grupo');
      expect(host.querySelector('[role="tab"], [role="tabpanel"]')).toBeNull();
      expect(tabButtons(host).every(tab => tab.getAttribute('href')?.startsWith('/admin'))).toBe(
        true,
      );
    });

    it('keeps the active organization slug on every section link', async () => {
      const { host } = await renderAt('/o/tup/admin/users', [allowing('all')]);

      const links = tabButtons(host).map(tab => tab.getAttribute('href'));
      expect(links.length).toBeGreaterThan(1);
      expect(links.every(link => link?.startsWith('/o/tup/admin/'))).toBe(true);
    });

    it('goes to a section when its tab is clicked', async () => {
      const { shell, host } = await renderAt('/admin/audit', [allowing('all')]);
      const router = TestBed.inject(Router);

      tabButtons(host)
        .find(tab => tabName(tab) === 'Constructor de reportes')
        ?.click();
      await shell.whenStable();

      expect(router.url).toBe('/admin/reports/builder');
    });

    it('keeps the current tab selected when a guard holds the navigation back', async () => {
      const { shell, host } = await renderAt('/admin/audit', [allowing('all')]);
      vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(false);

      tabButtons(host)
        .find(tab => tabName(tab) === 'Constructor de reportes')
        ?.click();
      await shell.whenStable();
      shell.detectChanges();

      const selected = tabButtons(host).filter(tab => tab.getAttribute('aria-current') === 'page');
      expect(selected.map(tabName)).toEqual(['Auditoría']);
    });
  });

  describe('counters', () => {
    const counterOf = (host: HTMLElement, name: string): string | undefined =>
      tabButtons(host)
        .find(tab => tabName(tab) === name)
        ?.querySelector('.tpi-count')
        ?.textContent?.trim();

    it('shows how many alerts are open and how many sources need attention', async () => {
      const { host } = await renderAt('/admin/alerts', [allowing('all')], {
        alerts: [{ id: 'a' }, { id: 'b' }],
        sources: [
          sourceOverview({ sourceTeam: 'T03', status: 'FAILING' }),
          sourceOverview({ sourceTeam: 'T02', status: 'ACTIVE' }),
        ],
      });

      expect(counterOf(host, 'Alertas y umbrales')).toBe('2');
      expect(counterOf(host, 'Monitor de datos')).toBe('1');
    });

    it('shows how many access requests wait for review on their tab', async () => {
      const { host } = await renderAt('/admin/users', [allowing('all')], { pendingRequests: 3 });

      expect(counterOf(host, 'Solicitudes de acceso')).toBe('3');
    });

    it('does not ask for the access requests of a user who cannot manage them', async () => {
      configure([allowing(['readUsers'])]);
      await TestBed.inject(Router).navigateByUrl('/admin/users');
      const shell = TestBed.createComponent(BackofficeShellComponent);
      shell.detectChanges();
      await shell.whenStable();

      const http = TestBed.inject(HttpTestingController);
      expect(http.match(req => req.url.includes('whitelist/requests')).length).toBe(0);
    });

    it('shows no counter when nothing needs attention', async () => {
      const { host } = await renderAt('/admin/alerts', [allowing('all')], {
        // A quiet or switched-off source is not a problem: the monitor shows it as such, too.
        sources: [
          sourceOverview({ sourceTeam: 'T02', status: 'IDLE' }),
          sourceOverview({ sourceTeam: 'T05', status: 'DISABLED' }),
        ],
      });

      expect(host.querySelector('.tpi-count')).toBeNull();
    });
  });

  describe('breadcrumb', () => {
    async function openAt(
      url: string,
    ): Promise<{ shell: HTMLElement; router: Router; settle: () => Promise<void> }> {
      configure([allowing('all')]);
      const router = TestBed.inject(Router);
      const shellFixture = TestBed.createComponent(BackofficeShellComponent);
      await router.navigateByUrl(url);
      shellFixture.detectChanges();
      await answerHealth(shellFixture);
      return {
        shell: shellFixture.nativeElement as HTMLElement,
        router,
        settle: async (): Promise<void> => {
          await shellFixture.whenStable();
          shellFixture.detectChanges();
        },
      };
    }

    it('is a single crumb on the overview', async () => {
      const { shell } = await openAt('/admin');

      expect(trail(shell)).not.toContain(' / ');
    });

    it('names the group and the active tab on a section', async () => {
      const { shell } = await openAt('/admin/users');

      // The group is named like its only tab, so the trail names it once.
      expect(trail(shell)).toBe('Usuarios');
    });

    it('adds the screen that hangs from the section, with the section as a way back', async () => {
      const { shell } = await openAt('/admin/parameters/PAR-01/history');

      expect(trail(shell)).toBe('Configuración / Parámetros / Historial de PAR-01');
    });

    it('keeps the user screens under the Users section', async () => {
      const { shell } = await openAt('/admin/users/new');

      expect(trail(shell)).toBe('Usuarios / Nuevo administrador');
    });

    describe('the course of the teacher panel', () => {
      const courseId = '0776184b-9e91-4a76-b1b3-759eb057f97a';

      /** Opens the teacher panel of a course, with the names the catalog knows. */
      async function openCourse(names: [string, string][]): Promise<HTMLElement> {
        configure([
          allowing('all'),
          {
            provide: AdminCourseCatalogService,
            useValue: {
              names: signal(new Map(names)),
              entries: signal([]),
              ensureLoaded: vi.fn(),
            },
          },
        ]);
        const router = TestBed.inject(Router);
        const shellFixture = TestBed.createComponent(BackofficeShellComponent);
        await router.navigateByUrl(`/admin/reports/teacher/${courseId}`);
        shellFixture.detectChanges();
        await answerHealth(shellFixture);
        TestBed.inject(HttpTestingController)
          .match(req => req.url.includes('course-cohorts'))
          .forEach(req => req.flush({}));
        await shellFixture.whenStable();
        shellFixture.detectChanges();
        return shellFixture.nativeElement as HTMLElement;
      }

      it('is named by its name in the breadcrumb, never by its identifier', async () => {
        const shell = await openCourse([[courseId, 'Programación IV']]);

        expect(trail(shell)).toBe('Monitoreo / Panel docente / Programación IV');
        expect(shell.textContent).not.toContain(courseId);
      });

      it('says it has no name, instead of showing its identifier, when none can be read', async () => {
        const shell = await openCourse([]);

        expect(trail(shell)).toBe('Monitoreo / Panel docente / Curso sin nombre');
        expect(shell.textContent).not.toContain(courseId);
        expect(shell.textContent).not.toContain(courseId.slice(0, 8));
      });
    });

    it('matchScreen_badlyEncodedSegment_returnsItRawInsteadOfThrowing', () => {
      // GIVEN: Angular's own router refuses such a URL, so the guard is tested on the function
      const segments = ['admin', 'parameters', ':key', 'history'];

      // WHEN / THEN
      expect(matchScreen('/admin/parameters/%E0%A4%A/history', segments)).toBe('%E0%A4%A');
      expect(matchScreen('/admin/parameters/PAR%2D01/history', segments)).toBe('PAR-01');
      expect(matchScreen('/admin/alerts', segments)).toBeNull();
    });

    it('names an old test cases link by its calibration section, the screen was removed', async () => {
      const { shell } = await openAt('/admin/llm/golden-set/cases');

      expect(trail(shell)).toBe('IA / Calibración');
    });

    it('keeps the calibration section as the parent of its launch screen', async () => {
      const { shell } = await openAt('/admin/llm/golden-set/launch');

      expect(trail(shell)).toBe('IA / Calibración / Lanzar calibración');
    });

    it('names the AI usage group and the screen on its summary', async () => {
      const { shell } = await openAt('/admin/ai-consumption');

      expect(trail(shell)).toBe('Consumo de IA / Resumen');
    });

    it('names the domain of the AI usage detail under Funcionalidades, with its translated name', async () => {
      const { shell } = await openAt('/admin/ai-consumption/domains/open_answer_grader');

      expect(trail(shell)).toBe('Consumo de IA / Funcionalidades / Evaluador Teórico');
    });

    it('shows a domain code it cannot name as it came, instead of an empty crumb', async () => {
      const { shell } = await openAt('/admin/ai-consumption/domains/unknown_domain');

      expect(trail(shell)).toBe('Consumo de IA / Funcionalidades / unknown_domain');
    });

    it('goes back to the section when its crumb is clicked', async () => {
      const { router, settle } = await openAt('/admin/parameters/PAR-01/history');
      const service = TestBed.inject(BreadcrumbService);

      service.go(service.items()[1]);
      await settle();

      expect(router.url).toBe('/admin/parameters');
    });

    it('goes to the first section of the group when the group crumb is clicked', async () => {
      const { router, settle } = await openAt('/admin/llm/golden-set/launch');
      const service = TestBed.inject(BreadcrumbService);

      service.go(service.items()[0]);
      await settle();

      expect(router.url).toBe('/admin/llm/providers');
    });
  });

  describe('back to home', () => {
    const backToHome = (host: HTMLElement): Element | null => host.querySelector('.back-to-home');

    it('does not render a duplicate back-to-home link on backoffice screens (the shell provides it)', async () => {
      for (const url of [
        '/admin/llm/models/tutor',
        '/admin/llm/models',
        '/admin/llm/golden-set/launch',
      ]) {
        const { host } = await renderAt(url, [allowing('all')]);
        expect(backToHome(host)).toBeNull();
      }
    });
  });
});
