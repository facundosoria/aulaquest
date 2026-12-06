import { type Provider } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { NEVER, Observable, of } from 'rxjs';
import { GenericPagination } from '@2026-p4-fe/ui';

import { beforeEach, describe, expect, it } from 'vitest';

import {
  provideEnglishI18n,
  provideFakeI18n,
  provideSpanishI18n,
} from '../../../../core/i18n/i18n-testing';
import { MiniProfile } from '../../../../core/models/mini-profile.model';
import { MiniProfileService } from '../../../../core/services/mini-profile.service';
import { snakeToCamel, transformKeys } from '../../../../core/utils/case-converter.util';
import {
  MODERATION_AUDIT_ACTIONS,
  type ModerationAuditItem,
} from '../../data-access/community.models';
import { toModerationAuditPage } from '../../data-access/moderation-audit';
import { MODERATION_AUDIT_BACKEND_PAGE } from '../../data-access/moderation-audit.fixtures';
import { ModerationAuditTableComponent } from './moderation-audit-table.component';

function item(overrides: Partial<ModerationAuditItem> = {}): ModerationAuditItem {
  return {
    id: 'audit-1',
    cohortId: 'cohort-1',
    createdAt: '2026-10-25T14:30:00Z',
    moderatorUserId: 'user-mod-1',
    moderatorDisplayName: 'Prof. Garcia',
    moderatorRole: 'PROFESSOR',
    isDelegated: false,
    action: 'HIDE_CONTENT',
    targetType: 'POST',
    targetId: 'post-100',
    targetPostId: 'post-100',
    targetExcerpt: 'Pregunta fuera de lugar',
    reason: 'Incumple normas',
    ...overrides,
  };
}

describe('ModerationAuditTableComponent', () => {
  let fixture: ComponentFixture<ModerationAuditTableComponent>;
  let component: ModerationAuditTableComponent;
  let host: HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ModerationAuditTableComponent],
      providers: [
        provideFakeI18n(),
        provideRouter([]),
        {
          provide: MiniProfileService,
          useValue: {
            get: (id: string): Observable<MiniProfile> =>
              id === 'user-mod-1'
                ? of({
                    id,
                    firstNames: 'Carlos',
                    lastNames: 'Docente',
                    currentRole: 'PROFESSOR',
                    username: 'cdocente',
                    status: 'ACTIVE',
                    avatarUrl: null,
                  })
                : NEVER,
          },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(ModerationAuditTableComponent);
    component = fixture.componentInstance;
    host = fixture.nativeElement as HTMLElement;
  });

  it('renders an empty state when there are no items and no active filters', () => {
    fixture.componentRef.setInput('items', []);
    fixture.componentRef.setInput('actionFilter', null);
    fixture.componentRef.setInput('moderatorFilter', null);
    fixture.detectChanges();

    const empty = host.querySelector('generic-empty-state');
    expect(empty).not.toBeNull();
    expect(host.querySelector('generic-table')).toBeNull();
  });

  it('renders a filtered empty state with reset button when filters yield no items', () => {
    let resetEmitted = false;
    component.resetFilters.subscribe(() => {
      resetEmitted = true;
    });

    fixture.componentRef.setInput('items', []);
    fixture.componentRef.setInput('actionFilter', 'HIDE_CONTENT');
    fixture.detectChanges();

    const empty = host.querySelector('generic-empty-state');
    expect(empty).not.toBeNull();

    const resetBtn = host.querySelector<HTMLButtonElement>('button[genericButton]');
    expect(resetBtn).not.toBeNull();
    resetBtn?.click();
    expect(resetEmitted).toBe(true);
  });

  it('renders skeleton lines while loading the first page', () => {
    fixture.componentRef.setInput('items', []);
    fixture.componentRef.setInput('loading', true);
    fixture.detectChanges();

    expect(host.querySelector('generic-skeleton')).not.toBeNull();
  });

  it('puts the date and the person first and sorts by the real values of the rows', () => {
    fixture.componentRef.setInput('items', [
      item({ id: 'old', createdAt: '2025-12-31T10:00:00Z', moderatorDisplayName: 'Zoe' }),
      item({ id: 'new', createdAt: '2026-01-02T10:00:00Z', moderatorDisplayName: 'Ana' }),
    ]);
    fixture.componentRef.setInput('total', 2);
    fixture.detectChanges();

    const headers = Array.from(host.querySelectorAll('table.tpi-data thead th')).map(th =>
      th.textContent?.trim(),
    );
    expect(headers.slice(0, 3)).toEqual([
      'community.moderation.audit.table.date',
      'community.moderation.audit.table.moderator',
      'community.moderation.audit.table.target',
    ]);

    const moderatorHeader = host.querySelectorAll<HTMLElement>('table.tpi-data thead th')[1];
    moderatorHeader.querySelector<HTMLButtonElement>('button')?.click();
    fixture.detectChanges();
    const firstModerator = host.querySelector('table.tpi-data tbody tr td:nth-child(2)');
    expect(firstModerator?.textContent?.trim()).toBe('Ana');
  });

  it('shows the link to the question as a button, with no underline of its own', () => {
    fixture.componentRef.setInput('items', [item({ targetExcerpt: null })]);
    fixture.componentRef.setInput('total', 1);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    fixture.detectChanges();

    const link = host.querySelector<HTMLAnchorElement>('table a[genericButton]');
    expect(link?.getAttribute('href')).toBe('/courses/cohort-1/community/posts/post-100');
    expect(link?.getAttribute('variant')).toBe('secondary');
    expect(host.querySelector('.target-link')).toBeNull();
  });

  it('keeps the pager under the table even with a single page', () => {
    fixture.componentRef.setInput('items', [item()]);
    fixture.componentRef.setInput('total', 1);
    fixture.detectChanges();

    expect(host.querySelector('generic-pagination')).not.toBeNull();
  });

  it('renders the audit table when items are present', () => {
    const row = item();
    fixture.componentRef.setInput('items', [row]);
    fixture.componentRef.setInput('total', 1);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    fixture.detectChanges();

    expect(host.querySelector('generic-table')).not.toBeNull();
  });

  it('shows the role and the action as badges, never as translation keys of unknown codes', () => {
    fixture.componentRef.setInput('items', [
      item({ action: 'LOCK_POST', moderatorRole: 'STUDENT' }),
    ]);
    fixture.componentRef.setInput('total', 1);
    fixture.detectChanges();

    const badges = Array.from(host.querySelectorAll('generic-table generic-badge')).map(badge =>
      badge.textContent?.trim(),
    );
    expect(badges).toContain('community.moderation.audit.roles.STUDENT');
    expect(badges).toContain('community.moderation.audit.actions.LOCK_POST');
  });

  it('offers the action codes the backend records in the action filter', () => {
    fixture.detectChanges();

    const options = Array.from(
      host.querySelectorAll<HTMLOptionElement>('generic-select select option'),
    ).map(option => option.value);
    expect(options).toEqual([
      '',
      'HIDE_CONTENT',
      'RESTORE_CONTENT',
      'CLOSE_POST',
      'REOPEN_POST',
      'LOCK_POST',
      'UNLOCK_POST',
      'MARK_DUPLICATE',
      'FEATURE_POST',
      'EDIT_TITLE',
      'EDIT_BODY',
      'EDIT_TAGS',
      'DISMISS_REPORT',
    ]);
  });

  it('reads an action or a role it does not know as words, and a missing role as unknown', () => {
    expect(component.actionLabel('ARCHIVE_POST')).toBe('Archive post');
    expect(component.roleLabel(null)).toBe('community.moderation.audit.roles.unknown');
    expect(component.actionTone('CLOSE_POST')).toBe('danger');
    expect(component.actionTone('REOPEN_POST')).toBe('success');
    expect(component.roleTone('PROFESSOR')).toBe('primary');
  });

  it('emits every keystroke of the search field and Enter with the current term', () => {
    const typed: string[] = [];
    const submitted: string[] = [];
    component.searchChange.subscribe(value => typed.push(value));
    component.searchSubmit.subscribe(value => submitted.push(value));
    fixture.componentRef.setInput('searchValue', 'oc');
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const input = host.querySelector<HTMLInputElement>('generic-search-field input');
    if (!input) throw new Error('Search field not rendered');
    input.value = 'ocu';
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));

    expect(typed).toEqual(['ocu']);
    expect(submitted).toEqual(['oc']);
  });

  it('treats an applied search as a filter: no results offer to reset', () => {
    fixture.componentRef.setInput('items', []);
    fixture.componentRef.setInput('searchTerm', 'nadie');
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const empty = host.querySelector('generic-empty-state');
    expect(empty?.textContent).toContain('community.moderation.audit.filteredEmptyTitle');
    expect(empty?.querySelector('button')).not.toBeNull();
  });

  it('emits actionFilterChange when action select changes', () => {
    let selected: string | null = 'unset';
    component.actionFilterChange.subscribe(val => {
      selected = val;
    });

    component.onActionChange('HIDE_CONTENT');
    expect(selected).toBe('HIDE_CONTENT');

    component.onActionChange('');
    expect(selected).toBeNull();
  });

  it('emits moderatorFilterChange when moderator select changes', () => {
    let selected: string | null = 'unset';
    component.moderatorFilterChange.subscribe(val => {
      selected = val;
    });

    component.onModeratorChange('mod-99');
    expect(selected).toBe('mod-99');

    component.onModeratorChange('');
    expect(selected).toBeNull();
  });

  it('renders pagination when total exceeds pageSize', () => {
    fixture.componentRef.setInput('items', [item()]);
    fixture.componentRef.setInput('total', 25);
    fixture.componentRef.setInput('pageSize', 10);
    fixture.detectChanges();

    expect(host.querySelector('generic-pagination')).not.toBeNull();
  });

  describe('pager', () => {
    function renderPager(page: number): void {
      fixture.componentRef.setInput('items', [item()]);
      fixture.componentRef.setInput('total', 25);
      fixture.componentRef.setInput('pageSize', 20);
      fixture.componentRef.setInput('page', page);
      fixture.detectChanges();
    }

    // The page-size picker is a generic-select since kit 0.19: use the pager's own contract.
    function pager(): GenericPagination {
      return fixture.debugElement.query(By.directive(GenericPagination))
        .componentInstance as GenericPagination;
    }

    it('offers the dense page sizes (20, 50 and custom), with the current size selected', () => {
      renderPager(0);

      expect(
        pager()
          .sizeOptions()
          .map(option => option.value),
      ).toEqual(['20', '50', 'custom']);
      expect(pager().maxPageSize()).toBe(50);
      expect(pager().pageSize()).toBe(20);
    });

    it('emits pageSizeChange with the size picked in the select', () => {
      renderPager(1);
      const sizes: number[] = [];
      const pages: number[] = [];
      component.pageSizeChange.subscribe(size => sizes.push(size));
      component.pageChange.subscribe(page => pages.push(page));

      pager().pickPageSize('50');

      expect(sizes).toEqual([50]);
      expect(pages).toEqual([0]);
    });

    it('still emits pageChange when the moderator moves to another page', () => {
      renderPager(0);
      const pages: number[] = [];
      component.pageChange.subscribe(page => pages.push(page));

      Array.from(host.querySelectorAll<HTMLButtonElement>('generic-pagination button'))
        .find(button => button.textContent?.trim() === '2')
        ?.click();

      expect(pages).toEqual([1]);
    });
  });

  it('computes correct target link for posts', () => {
    fixture.componentRef.setInput('cohortId', 'c-1');
    const link = component.targetLink(
      item({ targetType: 'POST', targetId: 'p-1', targetPostId: null }),
    );
    expect(link).toEqual(['/courses', 'c-1', 'community', 'posts', 'p-1']);
  });

  it('links an answer to its question at the answer itself', () => {
    fixture.componentRef.setInput('items', [
      item({ targetType: 'ANSWER', targetId: 'a-1', targetPostId: 'p-1', targetExcerpt: null }),
    ]);
    fixture.componentRef.setInput('total', 1);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    fixture.detectChanges();

    const link = host.querySelector<HTMLAnchorElement>('table a[genericButton]');
    expect(link?.getAttribute('href')).toBe('/courses/cohort-1/community/posts/p-1#answer-a-1');
  });

  it('links a comment to its question at the comment itself', () => {
    fixture.componentRef.setInput('items', [
      item({ targetType: 'COMMENT', targetId: 'c-1', targetPostId: 'p-1', targetExcerpt: null }),
    ]);
    fixture.componentRef.setInput('total', 1);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    fixture.detectChanges();

    const link = host.querySelector<HTMLAnchorElement>('table a[genericButton]');
    expect(link?.getAttribute('href')).toBe('/courses/cohort-1/community/posts/p-1#comment-c-1');
  });

  it('keeps an answer as plain text while its question is unknown', () => {
    fixture.componentRef.setInput('items', [
      item({ targetType: 'ANSWER', targetId: 'a-1', targetPostId: null, targetExcerpt: null }),
    ]);
    fixture.componentRef.setInput('total', 1);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    fixture.detectChanges();

    expect(host.querySelector('table a[genericButton]')).toBeNull();
  });
});

describe('ModerationAuditTableComponent with a real backend page', () => {
  const render = async (i18n: Provider): Promise<HTMLElement> => {
    await TestBed.configureTestingModule({
      imports: [ModerationAuditTableComponent],
      providers: [
        i18n,
        provideRouter([]),
        { provide: MiniProfileService, useValue: { get: (): Observable<MiniProfile> => NEVER } },
      ],
    }).compileComponents();
    const fixture = TestBed.createComponent(ModerationAuditTableComponent);
    const page = toModerationAuditPage(transformKeys(MODERATION_AUDIT_BACKEND_PAGE, snakeToCamel));
    fixture.componentRef.setInput('items', page.items);
    fixture.componentRef.setInput('total', page.total);
    fixture.componentRef.setInput('pageSize', 20);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  it('shows translated actions and roles, never raw keys, in Spanish', async () => {
    const host = await render(provideSpanishI18n());
    const text = host.querySelector('generic-table')?.textContent ?? '';

    expect(text).not.toContain('community.moderation');
    expect(text).not.toContain('undefined');
    expect(text).toContain('Cerrar publicación');
    expect(text).toContain('Editar etiquetas');
    expect(text).toContain('Docente (solo lectura)');
  });

  it('shows translated actions and roles, never raw keys, in English', async () => {
    const host = await render(provideEnglishI18n());
    const text = host.querySelector('generic-table')?.textContent ?? '';

    expect(text).not.toContain('community.moderation');
    expect(text).not.toContain('undefined');
    expect(text).toContain('Unlock post');
    expect(text).toContain('Administrator');
  });

  it('shows the dismissal of a report with its label, role and delegation, and filters by it', async () => {
    const host = await render(provideSpanishI18n());
    const options = Array.from(host.querySelectorAll('generic-select option')).map(
      option => (option as HTMLOptionElement).value,
    );
    expect(options).toContain('DISMISS_REPORT');

    const row = Array.from(host.querySelectorAll('generic-table tbody tr')).find(tr =>
      tr.textContent?.includes('Rechazar reporte'),
    );
    expect(row).toBeDefined();
    expect(row?.textContent).toContain('Alumno');
    expect(row?.textContent).toContain('Sí');
    expect(row?.textContent).not.toContain('Dismiss report');
  });

  it('offers one action filter option per action code the backend records', async () => {
    const host = await render(provideSpanishI18n());
    const options = Array.from(host.querySelectorAll('generic-select option')).map(
      option => (option as HTMLOptionElement).value,
    );

    expect(options.filter(value => value !== '')).toEqual(
      expect.arrayContaining([...MODERATION_AUDIT_ACTIONS]),
    );
    expect(options).not.toContain('CLOSE_QUESTION');
  });
});
