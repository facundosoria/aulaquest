import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import type { ItemCategory } from './item-category.models';
import { ITEM_CATEGORIES_PATH, ItemCategoryService } from './item-category.service';

describe('ItemCategoryService (categories of a course)', () => {
  let service: ItemCategoryService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(ItemCategoryService);
    http = TestBed.inject(HttpTestingController);
  });

  const tick = (): void => TestBed.tick();
  const isList = (url: string): boolean => url.includes(ITEM_CATEGORIES_PATH);

  it('asks for nothing until a course is chosen', () => {
    tick();
    http.expectNone(request => isList(request.url));
  });

  it('lists the categories of the course with ?cohortId=', () => {
    service.useCourse('c-1');
    tick();
    const request = http.expectOne(r => isList(r.url));
    expect(request.request.method).toBe('GET');
    expect(request.request.params.get('cohortId')).toBe('c-1');
    request.flush([]);
  });

  it('lists an explicit course without changing the course selected by the UI', () => {
    service.useCourse('origin');
    tick();
    http.expectOne(r => isList(r.url)).flush([]);

    service.listForCourse('destination').subscribe();
    const request = http.expectOne(
      r => r.method === 'GET' && isList(r.url) && r.params.get('cohortId') === 'destination',
    );
    request.flush([]);

    expect(service.cohortId()).toBe('origin');
  });

  it('creates an explicit subcategory and reuses it when a concurrent create returns 409', () => {
    let category: ItemCategory | undefined;
    service.createForCourse('destination', 'Algebra', 70).subscribe(value => (category = value));
    const post = http.expectOne(r => r.method === 'POST' && isList(r.url));
    expect(post.request.params.get('cohortId')).toBe('destination');
    expect(post.request.params.get('parentId')).toBe('70');
    post.flush({}, { status: 409, statusText: 'Conflict' });

    const list = http.expectOne(
      r => r.method === 'GET' && isList(r.url) && r.params.get('cohortId') === 'destination',
    );
    list.flush([{ id: 701, name: 'Algebra', itemCount: 0, parentId: 70 }]);

    expect(category?.id).toBe(701);
    expect(service.cohortId()).toBeUndefined();
  });

  it('creates a category in the course with ?cohortId=', () => {
    service.useCourse('c-1');
    tick();
    http.expectOne(r => isList(r.url)).flush([]);

    service.create('Angular').subscribe();
    const post = http.expectOne(r => r.method === 'POST' && isList(r.url));
    expect(post.request.params.get('cohortId')).toBe('c-1');
    expect(post.request.body).toEqual({ name: 'Angular' });
    post.flush({ id: 1, name: 'Angular', itemCount: 0, parentId: null });
    tick();
    http.match(r => isList(r.url));
  });

  it('reloads the categories after assigning, unless a bulk action asks to do it once at the end', () => {
    service.useCourse('c-1');
    tick();
    http.expectOne(r => isList(r.url)).flush([]);
    const reload = vi.spyOn(service, 'reload');

    service.assign(5, [1]).subscribe();
    http.expectOne(r => r.method === 'PUT').flush([]);
    expect(reload).toHaveBeenCalledTimes(1);

    service.assign(6, [1], false).subscribe();
    http.expectOne(r => r.method === 'PUT').flush([]);
    expect(reload).toHaveBeenCalledTimes(1);
  });

  it('does not call the backend to create without a course', () => {
    let failed: unknown;

    service.create('Angular').subscribe({
      error: (error: unknown) => {
        failed = error;
      },
    });

    http.expectNone(r => r.method === 'POST');
    expect(failed).toBeInstanceOf(Error);
  });

  it('creates a subcategory with ?parentId= next to the course', () => {
    service.useCourse('c-1');
    tick();
    http.expectOne(r => isList(r.url)).flush([]);

    service.create('Teoría', 7).subscribe();
    const post = http.expectOne(r => r.method === 'POST' && isList(r.url));
    expect(post.request.params.get('cohortId')).toBe('c-1');
    expect(post.request.params.get('parentId')).toBe('7');
    expect(post.request.body).toEqual({ name: 'Teoría' });
    post.flush({ id: 2, name: 'Teoría', itemCount: 0, parentId: 7 });
    tick();
    http.match(r => isList(r.url));
  });

  it('a first-level category sends no parentId', () => {
    service.useCourse('c-1');
    tick();
    http.expectOne(r => isList(r.url)).flush([]);

    service.create('Java').subscribe();
    const post = http.expectOne(r => r.method === 'POST' && isList(r.url));
    expect(post.request.params.has('parentId')).toBe(false);
    post.flush({ id: 1, name: 'Java', itemCount: 0, parentId: null });
    tick();
    http.match(r => isList(r.url));
  });

  it('follows the course: another course lists again', () => {
    service.useCourse('c-1');
    tick();
    http.expectOne(r => isList(r.url)).flush([]);
    service.useCourse('c-2');
    tick();
    const request = http.expectOne(r => isList(r.url));
    expect(request.request.params.get('cohortId')).toBe('c-2');
    request.flush([]);
  });

  describe('findOrCreateByName (the category named after the course)', () => {
    const isGet = (r: { method: string; url: string }): boolean =>
      r.method === 'GET' && isList(r.url);
    const isPost = (r: { method: string; url: string }): boolean =>
      r.method === 'POST' && isList(r.url);
    const category = (id: number, name: string, parentId: number | null = null): ItemCategory => ({
      id,
      name,
      itemCount: 0,
      parentId,
    });

    it('reuses the first-level category with that name, ignoring case, spaces and subcategories', () => {
      let id: number | undefined;
      service.findOrCreateByName('c-1', ' Programación IV ').subscribe(value => (id = value));

      const list = http.expectOne(isGet);
      expect(list.request.params.get('cohortId')).toBe('c-1');
      list.flush([category(9, 'programación iv', 3), category(5, ' PROGRAMACIÓN iv ')]);

      expect(id).toBe(5);
      http.expectNone(isPost);
    });

    it('creates it in the course when there is none', () => {
      let id: number | undefined;
      service.findOrCreateByName('c-1', 'Programación IV').subscribe(value => (id = value));
      http.expectOne(isGet).flush([category(1, 'Otra')]);

      const post = http.expectOne(isPost);
      expect(post.request.params.get('cohortId')).toBe('c-1');
      expect(post.request.body).toEqual({ name: 'Programación IV' });
      post.flush(category(8, 'Programación IV'));

      expect(id).toBe(8);
    });

    it('looks again when the name was taken in the meantime (409) and reuses that category', () => {
      let id: number | undefined;
      service.findOrCreateByName('c-1', 'Programación IV').subscribe(value => (id = value));
      http.expectOne(isGet).flush([]);
      http
        .expectOne(isPost)
        .flush(
          { message: 'name: item.category.name_taken' },
          { status: 409, statusText: 'Conflict' },
        );

      http.expectOne(isGet).flush([category(4, 'Programación IV')]);

      expect(id).toBe(4);
    });

    it('fails when a 409 finds nothing to reuse', () => {
      let failed: unknown;
      service.findOrCreateByName('c-1', 'Programación IV').subscribe({
        error: (error: unknown) => (failed = error),
      });
      http.expectOne(isGet).flush([]);
      http.expectOne(isPost).flush({}, { status: 409, statusText: 'Conflict' });
      http.expectOne(isGet).flush([]);

      expect(failed).toBeDefined();
    });

    it('lets any other failure through (403, a read-only professor)', () => {
      let status = 0;
      service.findOrCreateByName('c-1', 'Programación IV').subscribe({
        error: (error: { status: number }) => (status = error.status),
      });
      http.expectOne(isGet).flush([]);
      http.expectOne(isPost).flush({}, { status: 403, statusText: 'Forbidden' });

      expect(status).toBe(403);
    });

    it('cuts the name to the 60 characters the backend allows, without a trailing space', () => {
      service.findOrCreateByName('c-1', `${'a'.repeat(59)} bbbbbbbb`).subscribe();
      http.expectOne(isGet).flush([]);

      const post = http.expectOne(isPost);
      expect(post.request.body).toEqual({ name: 'a'.repeat(59) });
      post.flush(category(2, 'a'.repeat(59)));
    });

    it('asks for nothing when there is no name', () => {
      let failed: unknown;
      service.findOrCreateByName('c-1', '   ').subscribe({
        error: (error: unknown) => (failed = error),
      });

      http.expectNone(r => isList(r.url));
      expect(failed).toBeInstanceOf(Error);
    });
  });
});
