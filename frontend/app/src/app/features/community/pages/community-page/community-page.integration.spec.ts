import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { CommunityStore } from '../../data-access/community.store';
import { CommunityPageComponent } from './community-page.component';

/**
 * Wire-level integration: the page, the real store and the real service talk to a mocked backend
 * through the case-converter interceptor, so the snake_case contract of tpi-community is what
 * is asserted (not an assumption about the schema).
 */
describe('CommunityPageComponent with the forums API', () => {
  const cohortId = 'c-100';
  const forumsUrl = `/api/community/cohorts/${cohortId}/forums`;

  const wireForum = (
    id: string,
    title: string,
    order: number,
    archived = false,
  ): Record<string, unknown> => ({
    id,
    cohort_id: cohortId,
    title,
    description: null,
    display_order: order,
    is_official: true,
    is_archived: archived,
    created_by_user_id: 't-1',
    created_at: '2026-10-19T00:00:00Z',
  });

  const wireMe = {
    user_id: 'u-1',
    cohort_id: cohortId,
    cohort_role: 'PROFESSOR',
    is_cohort_moderator: false,
    is_read_only: false,
    permissions: {
      can_create_posts: true,
      can_reply: true,
      can_vote: true,
      can_edit_tags_and_titles: true,
      can_close_questions: true,
      can_mark_duplicates: true,
      can_hide_content: true,
      can_manage_reports: true,
      can_validate_officially: true,
      can_lock_posts: true,
      can_feature_posts: true,
      can_assign_moderators: true,
      can_view_audit: true,
      can_create_forums: true,
    },
  };

  let fixture: ComponentFixture<CommunityPageComponent>;
  let component: CommunityPageComponent;
  let http: HttpTestingController;
  let store: CommunityStore;
  let router: Router;

  /**
   * The page also loads the feed of the selected forum. This suite is about the forums API, so
   * the feed gets an empty page: left unanswered, the app would never become stable.
   */
  const answerFeed = (): void => {
    http
      .match(request => request.url.endsWith('/posts'))
      // Changing the forum cancels the request of the previous one, which cannot be answered.
      .filter(request => !request.cancelled)
      .forEach(request => request.flush({ items: [], page: 0, size: 20, total: 0 }));
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CommunityPageComponent],
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
        provideFakeI18n(),
      ],
    }).compileComponents();

    http = TestBed.inject(HttpTestingController);
    store = TestBed.inject(CommunityStore);
    router = TestBed.inject(Router);

    store.reset();
    store.setCohortId(cohortId);

    fixture = TestBed.createComponent(CommunityPageComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();

    // Same load the access guard performs, answered by the mocked backend.
    component.retry();
    http.expectOne(`/api/community/cohorts/${cohortId}/me`).flush(wireMe);
    http.expectOne(`/api/community/cohorts/${cohortId}`).flush({
      id: 'comm-1',
      cohort_id: cohortId,
      course_base_id: 'base-1',
      name: 'Comunidad',
      status: 'ACTIVE',
      created_at: '2026-10-19T00:00:00Z',
      archived_at: null,
    });
    http
      .expectOne(forumsUrl)
      .flush([
        wireForum('f-1', 'General', 0),
        wireForum('f-2', 'Dudas TP', 1),
        wireForum('f-old', 'Viejo', 2, true),
      ]);
    fixture.detectChanges();
    answerFeed();
  });

  it('reads the snake_case payload into the camelCase models', () => {
    expect(store.canManageForums()).toBe(true);
    expect(store.forums().map(f => f.displayOrder)).toEqual([0, 1, 2]);
    expect(store.forums()[2].isArchived).toBe(true);
  });

  it('sends the create request in snake_case and adopts the order the server returns', async () => {
    component.openCreateForm();

    component.submitForm({ title: 'Nuevo', description: '' });

    const create = http.expectOne(forumsUrl);
    expect(create.request.method).toBe('POST');
    // No display order: the server appends the new forum at the end.
    expect(create.request.body).toEqual({ title: 'Nuevo', description: '' });
    create.flush(wireForum('f-new', 'Nuevo', 1), { status: 201, statusText: 'Created' });
    // The list is re-read by a resource, which starts on the next change detection pass.
    fixture.detectChanges();

    // The server decides the order: display_order 1 ties with f-2, title breaks the tie.
    http
      .expectOne(forumsUrl)
      .flush([
        wireForum('f-1', 'General', 0),
        wireForum('f-2', 'Dudas TP', 1),
        wireForum('f-new', 'Nuevo', 1),
        wireForum('f-old', 'Viejo', 2, true),
      ]);
    // The URL follows the selection asynchronously and only then does the feed ask for the first
    // page of the new forum: it has to be answered while waiting, or the app never settles.
    await vi.waitFor(() => {
      fixture.detectChanges();
      answerFeed();
      expect(router.url).toContain('foro=f-new');
    });

    expect(store.forums().map(f => f.id)).toEqual(['f-1', 'f-2', 'f-new', 'f-old']);
    expect(store.selectedForumId()).toBe('f-new');
    expect(component.isFormOpen()).toBe(false);
    expect(router.url).toContain('foro=f-new');
  });

  it('saves a new forum order with one PUT, snake_case, and adopts the list the server returns', () => {
    const order = ['f-old', 'f-1', 'f-2'];

    component.onForumsReordered(order);

    // The new order shows at once, before the server answers.
    expect(store.forums().map(f => f.id)).toEqual(order);
    expect(component.isReordering()).toBe(true);
    const put = http.expectOne(`${forumsUrl}/order`);
    expect(put.request.method).toBe('PUT');
    expect(put.request.body).toEqual({ forum_ids: order });
    put.flush([
      wireForum('f-old', 'Viejo', 0, true),
      wireForum('f-1', 'General', 1),
      wireForum('f-2', 'Dudas TP', 2),
    ]);
    fixture.detectChanges();

    expect(component.isReordering()).toBe(false);
    expect(store.forums().map(f => [f.id, f.displayOrder])).toEqual([
      ['f-old', 0],
      ['f-1', 1],
      ['f-2', 2],
    ]);
    expect(store.forums()[0].isArchived).toBe(true);
    expect(store.selectedForumId()).toBeNull();
    http.expectNone(forumsUrl);
  });

  it('restores the previous order when the PUT of the order fails', () => {
    component.onForumsReordered(['f-old', 'f-1', 'f-2']);

    http.expectOne(`${forumsUrl}/order`).flush(
      {
        type: 'https://community/problems/validation-failed',
        title: 'Validation failed',
        status: 422,
      },
      { status: 422, statusText: 'Unprocessable Entity' },
    );
    fixture.detectChanges();

    expect(store.forums().map(f => f.id)).toEqual(['f-1', 'f-2', 'f-old']);
    expect(store.forums().map(f => f.displayOrder)).toEqual([0, 1, 2]);
    expect(component.isReordering()).toBe(false);
  });

  it('sends only the archived flag when archiving, after the confirmation', () => {
    store.setSelectedForumId('f-2');
    fixture.detectChanges();
    // The posts of the selected forum, which must keep their results through the archive.
    answerFeed();
    component.requestArchive(store.forums().find(f => f.id === 'f-2')!);
    http.expectNone(r => r.method === 'PATCH');

    component.confirmArchive();

    const patch = http.expectOne('/api/community/forums/f-2');
    expect(patch.request.method).toBe('PATCH');
    expect(patch.request.body).toEqual({ is_archived: true });
    patch.flush(wireForum('f-2', 'Dudas TP', 1, true));
    fixture.detectChanges();

    // The forum is swapped in place: neither the list nor the posts of the forum are asked again.
    http.expectNone(forumsUrl);
    http.expectNone(request => request.url.endsWith('/posts'));
    expect(store.forums().find(f => f.id === 'f-2')?.isArchived).toBe(true);
    expect(store.forums().map(f => f.id)).toEqual(['f-1', 'f-2', 'f-old']);
    expect(store.selectedForumId()).toBe('f-2');
  });

  it('deletes a forum with DELETE and goes to all forums without asking for the list', async () => {
    store.setSelectedForumId('f-2');
    fixture.detectChanges();
    answerFeed();
    component.requestForumDelete(store.forums().find(f => f.id === 'f-2')!);
    http.expectNone(r => r.method === 'DELETE');

    component.confirmForumDelete();

    const remove = http.expectOne('/api/community/forums/f-2');
    expect(remove.request.method).toBe('DELETE');
    remove.flush(null, { status: 204, statusText: 'No Content' });

    await vi.waitFor(() => {
      fixture.detectChanges();
      answerFeed();
      expect(store.selectedForumId()).toBeNull();
      expect(router.url).not.toContain('foro=');
    });
    http.expectNone(forumsUrl);
    expect(store.forums().map(f => f.id)).toEqual(['f-1', 'f-old']);
  });

  it('shows the server validation of title on the right field and keeps the drawer', () => {
    component.openCreateForm();

    component.submitForm({ title: ' ', description: '' });

    http.expectOne(forumsUrl).flush(
      {
        type: 'https://community/problems/validation-failed',
        title: 'Validation failed',
        status: 422,
        errors: [{ field: 'title', message: 'title must not be blank' }],
      },
      { status: 422, statusText: 'Unprocessable Entity' },
    );

    expect(component.isFormOpen()).toBe(true);
    expect(component.fieldErrors()).toEqual({
      title: 'community.forums.errors.field.title',
    });
    expect(store.forums().length).toBe(3);
  });

  it('turns a 409 from a read-only community into a message, not a retry loop', () => {
    component.openCreateForm();

    component.submitForm({ title: 'Nuevo', description: '' });

    http.expectOne(forumsUrl).flush(
      {
        type: 'https://community/problems/community-read-only',
        title: 'Read only',
        status: 409,
      },
      { status: 409, statusText: 'Conflict' },
    );

    expect(component.formError()).toBe('community.forums.errors.readOnly');
    http.expectNone(forumsUrl);
  });

  it('converts wire snake_case locked_count and unlocks_at in the resolutions tab and displays the blocking notice (HU-C7.2-T3)', async () => {
    component.feed.setTab('resolutions');

    await vi.waitFor(() => {
      fixture.detectChanges();
      const open = http
        .match(req => req.url.endsWith('/posts') && req.params.get('tab') === 'resolutions')
        .filter(req => !req.cancelled);
      expect(open.length).toBeGreaterThan(0);
      open.forEach(req =>
        req.flush({
          items: [],
          page: 0,
          size: 20,
          total: 0,
          locked_count: 2,
          unlocks_at: '2026-10-25T18:00:00Z',
        }),
      );
    });

    await vi.waitFor(() => {
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;
      const banner = host.querySelector('.locked-banner');
      expect(banner).not.toBeNull();
      expect(banner?.textContent).toContain('community.feed.lockedResolutions.multiple');
      expect(host.querySelector('.locked-date')?.textContent).toContain(
        'community.feed.lockedResolutions.unlocksAt',
      );
    });
  });
});
