import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericTooltip } from '@2026-p4-fe/ui';

import { environment } from '../../../../../../../environments/environment';
import { I18nPort } from '../../../../../../core/i18n';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../../../../core/interceptors/case-converter.interceptor';
import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';
import { UserLookup, UserLookupService } from '../../../../data-access/user-lookup.service';
import { AUDIT_URL } from '../../data-access/admin-audit.service';
import { AuditChangeDrawerComponent } from '../../ui/audit-change-drawer/audit-change-drawer.component';
import { AdminAuditPageComponent } from './admin-audit-page.component';

const AUDIT_REQUEST_URL = `${environment.apiUrl}${AUDIT_URL}`;

/** Entry as the backend writes it, with the keys of the stored values untouched (BE #215). */
const WIRE_PAGE = {
  items: [
    {
      event_id: 'evt-change',
      event_type: 'PARAMETER_CHANGED',
      occurred_at: '2026-10-20T17:30:00Z',
      correlation_id: '00-trace-change-01',
      actor_id: 'SYSTEM',
      role: 'ADMIN',
      source: 'backoffice-service',
      payload: { param_key: 'PAR-12', reason: 'Ajuste de vidas' },
      entity_type: 'GLOBAL_PARAMETER',
      entity_key: 'PAR-12',
      summary_label: 'Vidas del alumno',
      old_value: { initial_lives: 3, max_lives: 3 },
      new_value: { initial_lives: 5, max_lives: 5 },
    },
    {
      event_id: 'evt-created',
      event_type: 'PARAMETER_DEFINITION_CREATED',
      occurred_at: '2026-10-21T10:00:00Z',
      correlation_id: '00-trace-created-01',
      actor_id: 'SYSTEM',
      role: 'ADMIN',
      source: 'backoffice-service',
      payload: { param_key: 'PAR-30' },
      entity_type: 'PARAMETER_DEFINITION',
      entity_key: 'PAR-30',
      summary_label: 'Nuevo parametro',
      old_value: null,
      new_value: { param_key: 'PAR-30', value_type: 'INTEGER' },
    },
  ],
  total: 2,
  next_offset: null,
};

/**
 * Cross-testing of S3-15 and S3-17 (Maximo): the before/after view end to end. The unit specs
 * check `toAuditPage` and the drawer apart, with typed entries; this spec runs the real page,
 * the real `AdminAuditService`, the real case converter and the real drawer, and reads a wire
 * page written the way the backend writes it.
 */
describe('AdminAuditPageComponent with the real wire payload (cross-testing S3-15, S3-17)', () => {
  let fixture: ComponentFixture<AdminAuditPageComponent>;
  let httpTesting: HttpTestingController;
  let i18n: I18nPort;

  /** Answers the open audit request and renders the page. */
  async function answerAudit(body: object = WIRE_PAGE): Promise<void> {
    TestBed.tick();
    const request: TestRequest = httpTesting.expectOne(
      candidate => candidate.url === AUDIT_REQUEST_URL,
    );
    request.flush(body);
    await TestBed.inject(ApplicationRef).whenStable();
    fixture.detectChanges();
  }

  /** Root element typed, so the DOM queries below are checked by the compiler. */
  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  /** Opens the detail of the row at `position`, as the ADMIN clicks "Ver cambio". */
  function openRow(position: number): void {
    const buttons = root().querySelectorAll<HTMLElement>(
      'app-admin-audit-table generic-dropdown button[aria-haspopup="menu"]',
    );
    buttons[position].click();
    fixture.detectChanges();
    document.body.querySelector<HTMLButtonElement>('[role="menuitem"]')?.click();
    fixture.detectChanges();
  }

  function drawerText(): string {
    return root().textContent ?? '';
  }

  beforeEach(() => {
    const lookupStub = {
      users: signal<ReadonlyMap<string, UserLookup>>(new Map()),
      unknown: signal<ReadonlySet<string>>(new Set()),
      failed: signal<ReadonlySet<string>>(new Set()),
      pending: signal(false),
      request: vi.fn(),
    };
    TestBed.configureTestingModule({
      imports: [AdminAuditPageComponent],
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideSpanishI18n(),
      ],
    }).overrideComponent(AdminAuditPageComponent, {
      set: { providers: [{ provide: UserLookupService, useValue: lookupStub }] },
    });
    httpTesting = TestBed.inject(HttpTestingController);
    i18n = TestBed.inject(I18nPort);
    fixture = TestBed.createComponent(AdminAuditPageComponent);
    fixture.detectChanges();
  });

  afterEach(() => httpTesting.verify());

  it('changeWithBeforeAndAfter_showsTheRowAndTheReadableKeysInTheDiff', async () => {
    // GIVEN a page with one change of two stored keys
    await answerAudit();

    // THEN the row names the resource, never the UUID
    expect(drawerText()).toContain('Vidas del alumno');
    expect(drawerText()).toContain(i18n.t('admin.backoffice.audit.events.parameterChanged'));

    // WHEN the ADMIN opens its detail
    openRow(0);

    // THEN the drawer subtitle shows the resource key
    expect(drawerText()).toContain('PAR-12');

    // THEN the comparison has the Before and After columns the ADMIN reads
    expect(drawerText()).toContain(i18n.t('admin.backoffice.audit.diff.before'));
    expect(drawerText()).toContain(i18n.t('admin.backoffice.audit.diff.after'));

    // THEN readable keys retain the stored names in keyboard-accessible support tooltips (S3-17)
    expect(drawerText()).toContain('Vidas iniciales');
    expect(drawerText()).toContain('Vidas máximas');
    expect(drawerText()).not.toContain('initial_lives');
    const stored = fixture.debugElement
      .queryAll(By.directive(GenericTooltip))
      .map(node => (node.componentInstance as GenericTooltip).text());
    expect(stored).toEqual(expect.arrayContaining(['initial_lives', 'max_lives']));
    expect(drawerText()).toContain('3');
    expect(drawerText()).toContain('5');
  });

  it('changedObject_marksOnlyTheKeysThatChanged', async () => {
    // GIVEN a change where every stored key changed
    await answerAudit();
    openRow(0);

    // WHEN the comparison is on screen
    // THEN it carries one changed badge per changed key, with a text and not only a colour
    const changed = i18n.t('admin.backoffice.audit.detail.changed');
    const badgeCount = Array.from(root().querySelectorAll<HTMLElement>('generic-badge')).filter(
      badge => badge.textContent?.trim() === changed,
    ).length;
    expect(badgeCount).toBe(2);
  });

  it('keyboardMenu_detailClosesBackToThePersistentThreeDotTrigger', async () => {
    await answerAudit();
    const trigger = root().querySelector<HTMLButtonElement>(
      'app-admin-audit-table generic-dropdown button[aria-haspopup="menu"]',
    );
    expect(trigger).not.toBeNull();
    trigger!.focus();
    trigger!.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
    fixture.detectChanges();
    await fixture.whenStable();
    const item = document.body.querySelector<HTMLButtonElement>('[role="menuitem"]');
    expect(item).not.toBeNull();
    expect(document.activeElement).toBe(item);

    item!.click();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(root().querySelector('app-audit-diff')).not.toBeNull();
    expect(document.body.querySelector('[role="menu"]')).toBeNull();
    const close = root().querySelector<HTMLButtonElement>(
      'generic-drawer button[aria-label="Cerrar"]',
    );
    expect(close).not.toBeNull();
    close!.click();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(document.activeElement).toBe(trigger);
  });

  it('creation_rendersTheNewRecordWithoutChangedBadges', async () => {
    // GIVEN a creation: the backend sends null before and the stored object after
    await answerAudit();

    // THEN the row summarises the fields the new record starts with
    expect(drawerText()).toContain(
      i18n.t('admin.backoffice.audit.table.createdFields', { count: 2 }),
    );

    // WHEN the ADMIN opens its detail
    openRow(1);

    // THEN the table lists the initial values (no Before column) and no line is marked as a change
    expect(drawerText()).toContain(i18n.t('admin.backoffice.audit.diff.initialNote'));
    const headers = Array.from(root().querySelectorAll('app-audit-diff th'), th =>
      th.textContent?.trim(),
    );
    expect(headers).toEqual([
      i18n.t('admin.backoffice.audit.diff.field'),
      i18n.t('admin.backoffice.audit.diff.initialValue'),
    ]);
    const changed = i18n.t('admin.backoffice.audit.detail.changed');
    expect(
      Array.from(root().querySelectorAll<HTMLElement>('generic-badge')).some(
        badge => badge.textContent?.trim() === changed,
      ),
    ).toBe(false);
  });

  it('payloadWithStoredKeys_keepsThemAndShowsTheReason', async () => {
    // GIVEN the payload stores `param_key` and a camelCase key of an older row
    await answerAudit({
      items: [
        {
          ...WIRE_PAGE.items[0],
          payload: { param_key: 'PAR-12', initialLives: 3, reason: 'Ajuste de vidas' },
        },
      ],
      total: 1,
      next_offset: null,
    });

    // WHEN the ADMIN opens the detail
    openRow(0);

    // THEN the drawer receives the payload exactly as it was stored (S3-17)
    const drawer = fixture.debugElement.query(By.directive(AuditChangeDrawerComponent))
      .componentInstance as AuditChangeDrawerComponent;
    expect(drawer.entry()?.payload).toEqual({
      param_key: 'PAR-12',
      initialLives: 3,
      reason: 'Ajuste de vidas',
    });
    expect(drawer.entry()?.payload).not.toHaveProperty('paramKey');
    expect(drawerText()).toContain(i18n.t('admin.backoffice.audit.diff.reason'));
    expect(drawerText()).toContain('Ajuste de vidas');
  });

  it('entryWithoutEventId_isStillShownWithARowId', async () => {
    // GIVEN the backend mapper leaves the id of an entry empty
    await answerAudit({
      items: [
        {
          event_id: null,
          event_type: 'PARAMETER_CHANGED',
          occurred_at: '2026-10-20T17:30:00Z',
          actor_id: 'SYSTEM',
          role: 'ADMIN',
          source: 'backoffice-service',
          payload: null,
          entity_type: 'GLOBAL_PARAMETER',
          entity_key: 'PAR-12',
          summary_label: 'Vidas del alumno',
          old_value: 3,
          new_value: 5,
        },
      ],
      total: 1,
      next_offset: null,
    });

    // THEN the entry is not dropped from the trail and its detail opens
    openRow(0);
    expect(drawerText()).toContain('PAR-12');
    expect(drawerText()).toContain(i18n.t('admin.backoffice.audit.diff.before'));
  });

  it('courseSnapshotWithoutAuthor_wireRoundTrip_rendersNoAuthorSummaryAndSnapshotDiff', async () => {
    // GIVEN a course snapshot wire item without actor_id or summary_label
    await answerAudit({
      items: [
        {
          event_id: 'evt-course-wire',
          event_type: 'COURSE_COHORT_AI_TOGGLED',
          occurred_at: '2026-10-20T17:30:00Z',
          correlation_id: '00-trace-course-01',
          actor_id: null,
          actor_name: null,
          actor_kind: 'SYSTEM',
          role: null,
          source: 'course-service',
          payload: null,
          entity_type: 'COURSE_COHORT',
          entity_key: 'COH-1A2B3C4D',
          summary_label: null,
          old_value: null,
          new_value: { ai_enabled: true },
        },
      ],
      total: 1,
      next_offset: null,
    });

    // THEN the table names the unattributed author and unnamed course, never the internal code
    expect(root().textContent).toContain('Responsable no identificado');
    expect(root().textContent).toContain('Curso sin nombre');
    expect(root().textContent).not.toContain('COH-1A2B3C4D');

    // WHEN opening the drawer
    openRow(0);

    // THEN the drawer shows the passive summary, snapshot note, and "Valor" header
    const drawer = root().querySelector('app-audit-change-drawer')?.textContent ?? '';
    expect(drawer).toContain('Responsable no identificado');
    expect(drawer).toContain('Se actualizó la IA de «Curso sin nombre».');
    expect(drawer).toContain('Detalle del evento: valores registrados en el momento del cambio.');
    expect(drawer).toContain('Valor');
    expect(drawer).toContain('Activada');
  });

  it('courseSnapshotWithSyntheticSummaryLabelEqualToEntityKey_usesCourseFallbackInTableAndDrawer', async () => {
    // GIVEN the real backend wire where summary_label falls back to entity_key (COH-1A2B3C4D)
    await answerAudit({
      items: [
        {
          event_id: 'evt-course-coh-unnamed',
          event_type: 'COURSE_COHORT_AI_TOGGLED',
          occurred_at: '2026-10-20T17:30:00Z',
          correlation_id: '00-trace-course-02',
          actor_id: null,
          actor_name: null,
          actor_kind: 'SYSTEM',
          role: null,
          source: 'course-service',
          payload: null,
          entity_type: 'COURSE_COHORT',
          entity_key: 'COH-1A2B3C4D',
          summary_label: 'COH-1A2B3C4D',
          old_value: null,
          new_value: { ai_enabled: true },
        },
        {
          event_id: 'evt-course-coh-snap',
          event_type: 'COURSE_COHORT_ACTIVATED',
          occurred_at: '2026-10-20T17:20:00Z',
          correlation_id: '00-trace-course-03',
          actor_id: null,
          actor_name: null,
          actor_kind: 'SYSTEM',
          role: null,
          source: 'course-service',
          payload: null,
          entity_type: 'COURSE_COHORT',
          entity_key: 'COH-5E6F7A8B',
          summary_label: 'COH-5E6F7A8B',
          old_value: null,
          new_value: { status: 'ACTIVE', course_name: 'Sistemas Operativos' },
        },
      ],
      total: 2,
      next_offset: null,
    });

    // THEN neither internal COH- key leaks in the table or drawer
    expect(root().textContent).toContain('Curso sin nombre');
    expect(root().textContent).toContain('Sistemas Operativos');
    expect(root().textContent).not.toContain('COH-1A2B3C4D');
    expect(root().textContent).not.toContain('COH-5E6F7A8B');

    openRow(0);
    const unnamedDrawer = root().querySelector('app-audit-change-drawer')?.textContent ?? '';
    expect(unnamedDrawer).toContain('Curso sin nombre');
    expect(unnamedDrawer).toContain('Se actualizó la IA de «Curso sin nombre».');
    expect(unnamedDrawer).not.toContain('COH-1A2B3C4D');

    openRow(1);
    const snapshotDrawer = root().querySelector('app-audit-change-drawer')?.textContent ?? '';
    expect(snapshotDrawer).toContain('Sistemas Operativos');
    expect(snapshotDrawer).toContain('Se activó la comisión «Sistemas Operativos».');
    expect(snapshotDrawer).not.toContain('COH-5E6F7A8B');
  });
  it('courseWireWithSyntheticLabelAndAuthor_prefersCatalogOverSnapshotInTableHeadingAndSummary', async () => {
    // GIVEN a resolved catalog and the exact synthetic label published by the backend
    const catalogNames = vi.spyOn(TestBed.inject(AdminCourseCatalogService), 'names');
    catalogNames.mockReturnValue(new Map([['cohort-42', 'Catalog course']]));
    try {
      await answerAudit({
        items: [
          {
            event_id: 'evt-course-with-author',
            event_type: 'COURSE_COHORT_ACTIVATED',
            occurred_at: '2026-10-20T17:30:00Z',
            actor_id: 'user-42',
            actor_name: 'Ana',
            actor_kind: 'USER',
            role: 'ADMIN',
            source: 'course-service',
            entity_type: 'COURSE_COHORT',
            entity_key: 'COH-1A2B3C4D',
            summary_label: 'COH-1A2B3C4D',
            course_id: 'cohort-42',
            old_value: null,
            new_value: { status: 'ACTIVE', course_name: 'Snapshot course' },
          },
        ],
        total: 1,
        next_offset: null,
      });

      // WHEN the administrator opens the real HTTP audit entry
      expect(root().textContent).toContain('Catalog course');
      openRow(0);

      // THEN the shared resolved heading also names the active-author summary
      expect(fixture.componentInstance.openChangeTitle()).toBe('Catalog course');
      const drawer = root().querySelector('app-audit-change-drawer')?.textContent ?? '';
      expect(drawer).toContain(
        i18n.t('admin.backoffice.audit.diff.summary.courseCohortActivated', {
          actor: 'Ana',
          name: 'Catalog course',
        }),
      );
      expect(drawer).not.toContain('COH-1A2B3C4D');
    } finally {
      catalogNames.mockRestore();
    }
  });
});
