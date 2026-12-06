import { Subject } from 'rxjs';
import { describe, expect, it } from 'vitest';

import {
  MAX_BATCH_RESOURCES,
  ResourceBatchState,
  titleFromFileName,
  type ResourceUploadPort,
} from './resource-wizard.batch';
import type { ResourceUploadEvent } from './resource-wizard.upload';

/** A port that records the uploads and lets the test answer each one. */
function fakePort(): {
  port: ResourceUploadPort;
  starts: { file: File; title: string; events: Subject<ResourceUploadEvent> }[];
  discarded: string[];
} {
  const starts: { file: File; title: string; events: Subject<ResourceUploadEvent> }[] = [];
  const discarded: string[] = [];
  const port: ResourceUploadPort = {
    start: (file, title) => {
      const events = new Subject<ResourceUploadEvent>();
      starts.push({ file, title, events });
      return events.asObservable();
    },
    discard: id => discarded.push(id),
    describe: error => (error instanceof Error ? error.message : 'sin detalle'),
  };
  return { port, starts, discarded };
}

function pdf(name = 'apunte-unidad-2.pdf'): File {
  return new File(['contenido'], name, { type: 'application/pdf' });
}

function batchWith(port: ResourceUploadPort | null = null): ResourceBatchState {
  return new ResourceBatchState(() => port);
}

describe('ResourceBatchState: the list', () => {
  it('holds up to eight resources and says when it is full', () => {
    const batch = batchWith();
    for (let i = 1; i < MAX_BATCH_RESOURCES; i++) expect(batch.add()).toBe(true);

    expect(batch.count()).toBe(MAX_BATCH_RESOURCES);
    expect(batch.canAdd()).toBe(false);
    expect(batch.add()).toBe(false);
    expect(batch.count()).toBe(MAX_BATCH_RESOURCES);
  });

  it('keeps the order in which the resources were added and moves between them', () => {
    const batch = batchWith();
    batch.add();
    batch.add();
    const ids = batch.items().map(entry => entry.id);

    expect(ids).toEqual([...ids].sort((a, b) => a - b));
    expect(batch.active().id).toBe(ids[2]);
    batch.move(-1);
    expect(batch.active().id).toBe(ids[1]);
    batch.move(-1);
    batch.move(-1);
    expect(batch.active().id).toBe(ids[0]);
  });

  it('never removes the last resource', () => {
    const batch = batchWith();
    expect(batch.remove(batch.active().id)).toBe(false);
    expect(batch.count()).toBe(1);

    batch.add();
    expect(batch.remove(batch.active().id)).toBe(true);
    expect(batch.count()).toBe(1);
  });

  it('shows the resource that stays after removing the one in the editor', () => {
    const batch = batchWith();
    batch.add();
    const [first, second] = batch.items().map(entry => entry.id);
    batch.select(second);

    batch.remove(second);
    expect(batch.active().id).toBe(first);
  });

  it('keeps the availability of each resource apart: setting one leaves the others as they were', () => {
    const batch = batchWith();
    batch.add();
    batch.state.setAvailability({ kind: 'from', from: '2026-11-20' });
    const kinds = batch.items().map(entry => entry.state.availability().kind);
    expect(kinds.filter(kind => kind === 'from')).toHaveLength(1);
    expect(kinds.filter(kind => kind === 'always')).toHaveLength(1);
  });
});

describe('ResourceBatchState: uploads', () => {
  it('starts the upload when a file is picked, titled with the file name when none was written', () => {
    const { port, starts } = fakePort();
    const batch = batchWith(port);
    batch.attachFile(batch.active().id, pdf());

    expect(starts).toHaveLength(1);
    expect(starts[0].title).toBe('Apunte unidad 2');
    expect(batch.active().state.draft().title).toBe('Apunte unidad 2');
  });

  it('keeps the title the teacher wrote', () => {
    const { port, starts } = fakePort();
    const batch = batchWith(port);
    batch.state.patch({ title: 'Guía de clase' });
    batch.attachFile(batch.active().id, pdf());

    expect(starts[0].title).toBe('Guía de clase');
  });

  it('follows the upload: created, then the progress, then ready with the content', () => {
    const { port, starts } = fakePort();
    const batch = batchWith(port);
    const entry = batch.active();
    batch.attachFile(entry.id, pdf());

    starts[0].events.next({ kind: 'created', contentId: 'c1' });
    starts[0].events.next({ kind: 'progress', percent: 40 });
    expect(entry.upload()).toEqual({
      kind: 'uploading',
      percent: 40,
      contentId: 'c1',
      title: 'Apunte unidad 2',
    });
    expect(batch.pendingUploads()).toBe(1);

    starts[0].events.next({ kind: 'done', contentId: 'c1', rowVersion: 3 });
    expect(batch.pendingUploads()).toBe(0);
    expect(batch.uploadedOf(entry)).toEqual({
      contentId: 'c1',
      title: 'Apunte unidad 2',
      rowVersion: 3,
    });
  });

  it('counts the uploads still running, so the alta can wait for them', () => {
    const { port, starts } = fakePort();
    const batch = batchWith(port);
    batch.attachFile(batch.active().id, pdf('a.pdf'));
    batch.add();
    batch.attachFile(batch.active().id, pdf('b.pdf'));

    expect(batch.pendingUploads()).toBe(2);
    starts[0].events.next({ kind: 'done', contentId: 'c1', rowVersion: 1 });
    expect(batch.pendingUploads()).toBe(1);
  });

  it('drops the file and keeps the reason when the upload fails', () => {
    const { port, starts } = fakePort();
    const batch = batchWith(port);
    const entry = batch.active();
    batch.attachFile(entry.id, pdf());

    starts[0].events.error(new Error('Upload failed with status 500'));

    expect(entry.state.draft().file).toBeNull();
    expect(entry.upload()).toEqual({ kind: 'failed', reason: 'Upload failed with status 500' });
    expect(batch.pendingUploads()).toBe(0);
  });

  it('deletes the content of a file that is replaced', () => {
    const { port, starts, discarded } = fakePort();
    const batch = batchWith(port);
    const entry = batch.active();
    batch.attachFile(entry.id, pdf('a.pdf'));
    starts[0].events.next({ kind: 'done', contentId: 'c1', rowVersion: 1 });

    batch.attachFile(entry.id, pdf('b.pdf'));

    expect(discarded).toEqual(['c1']);
    expect(starts).toHaveLength(2);
    expect(batch.uploadedOf(entry)).toBeNull();
  });

  it('deletes the content of a resource that is removed, and keeps it when it was added to the course', () => {
    const { port, starts, discarded } = fakePort();
    const batch = batchWith(port);
    batch.attachFile(batch.active().id, pdf('a.pdf'));
    starts[0].events.next({ kind: 'done', contentId: 'c1', rowVersion: 1 });
    batch.add();
    batch.attachFile(batch.active().id, pdf('b.pdf'));
    starts[1].events.next({ kind: 'done', contentId: 'c2', rowVersion: 1 });

    batch.remove(batch.items()[0].id);
    expect(discarded).toEqual(['c1']);

    batch.forget([batch.items()[0].id]);
    expect(discarded).toEqual(['c1']);
    expect(batch.count()).toBe(1);
  });

  it('gives the batch a resource again when everything was forgotten', () => {
    const batch = batchWith();
    const ids = batch.items().map(entry => entry.id);
    batch.forget(ids);

    expect(batch.count()).toBe(1);
    expect(batch.items()[0].id).not.toBe(ids[0]);
  });

  it('deletes every upload that the alta will not use when the teacher leaves', () => {
    const { port, starts, discarded } = fakePort();
    const batch = batchWith(port);
    batch.attachFile(batch.active().id, pdf('a.pdf'));
    starts[0].events.next({ kind: 'done', contentId: 'c1', rowVersion: 1 });

    batch.discardUploads();

    expect(discarded).toEqual(['c1']);
  });

  it('keeps files without uploading when there is no port', () => {
    const batch = batchWith(null);
    const entry = batch.active();
    batch.attachFile(entry.id, pdf());

    expect(entry.state.draft().file).not.toBeNull();
    expect(entry.upload()).toEqual({ kind: 'none' });
    expect(batch.pendingUploads()).toBe(0);
  });
});

describe('ResourceBatchState: validity and submission', () => {
  it('names what is missing in each resource', () => {
    const batch = batchWith();
    expect(batch.missingOf(batch.active())).toEqual(['type', 'title']);

    batch.state.pickKind('link');
    batch.state.patch({ title: 'Guía', linkUrl: 'https://example.com' });
    expect(batch.missingOf(batch.active())).toEqual([]);
  });

  describe('repeated titles', () => {
    function linkOf(batch: ResourceBatchState, title: string): void {
      batch.state.pickKind('link');
      batch.state.patch({ title, linkUrl: 'https://example.com' });
    }

    it('refuses two resources of the batch with the same title, ignoring case and outer spaces', () => {
      const batch = batchWith();
      linkOf(batch, 'Guía SQL');
      batch.add();
      linkOf(batch, '  guía sql ');
      const [first, second] = batch.items();

      expect(batch.missingOf(first)).toEqual(['duplicate']);
      expect(batch.missingOf(second)).toEqual(['duplicate']);
      expect(second.state.issues()).toContainEqual({ field: 'title', reason: 'duplicate' });
      expect(batch.goTo(2)).toBe(false);

      second.state.patch({ title: 'Guía SQL avanzada' });
      expect(batch.missingOf(first)).toEqual([]);
      expect(batch.goTo(2)).toBe(true);
    });

    it('refuses a title already used in the unit', () => {
      const batch = new ResourceBatchState(
        () => null,
        () => ['Apunte 1', 'Guía SQL'],
      );
      linkOf(batch, 'GUÍA SQL');

      expect(batch.missingOf(batch.active())).toEqual(['duplicate']);
      expect(batch.submission()).toBeNull();
    });

    it('accepts a title the unit does not have', () => {
      const batch = new ResourceBatchState(
        () => null,
        () => ['Apunte 1'],
      );
      linkOf(batch, 'Apunte 2');

      expect(batch.missingOf(batch.active())).toEqual([]);
    });

    it('frees the title when the repeated resource is removed', () => {
      const batch = batchWith();
      linkOf(batch, 'Guía');
      batch.add();
      linkOf(batch, 'Guía');
      batch.remove(batch.active().id);

      expect(batch.missingOf(batch.active())).toEqual([]);
    });

    it('reports an empty title as missing, never as repeated', () => {
      const batch = batchWith();
      batch.state.pickKind('link');
      batch.state.patch({ linkUrl: 'https://example.com' });
      batch.add();
      batch.state.pickKind('link');
      batch.state.patch({ linkUrl: 'https://example.com' });

      expect(batch.missingOf(batch.active())).toEqual(['title']);
    });
  });

  it('names a title that is out of length as something invalid, not as missing', () => {
    const batch = batchWith();
    batch.state.pickKind('link');
    batch.state.patch({ title: 'a', linkUrl: 'https://example.com' });
    expect(batch.missingOf(batch.active())).toEqual(['invalid']);
  });

  it('opens the resource the roadmap refused on step 1, selected, with its field marked', () => {
    const batch = batchWith();
    const first = batch.active();
    first.state.pickKind('link');
    first.state.patch({ title: 'Guía', linkUrl: 'https://example.com' });
    batch.add();
    const second = batch.active();
    second.state.pickKind('link');
    second.state.patch({ title: 'Lectura', linkUrl: 'https://example.com/b' });
    expect(batch.goTo(3)).toBe(true);
    expect(batch.state.step()).toBe(3);

    batch.showServerError(first.id, { field: 'title', message: 'Nombre rechazado.' });

    expect(batch.active().id).toBe(first.id);
    expect(batch.state.step()).toBe(1);
    expect(first.state.serverError()).toEqual({ field: 'title', message: 'Nombre rechazado.' });
    expect(second.state.serverError()).toBeNull();
  });

  it('goes to the first resource that is not valid, and shows it', () => {
    const batch = batchWith();
    const first = batch.active();
    first.state.pickKind('link');
    first.state.patch({ title: 'Guía', linkUrl: 'https://example.com' });
    batch.add();
    const second = batch.active();

    select(batch, first.id);
    expect(batch.goTo(2)).toBe(false);
    expect(batch.active().id).toBe(second.id);
    expect(batch.state.step()).toBe(1);
    expect(batch.state.contentErrorsShown()).toBe(true);
  });

  it('does not leave the availability step while another resource has no date', () => {
    const batch = batchWith();
    const first = batch.active();
    first.state.pickKind('link');
    first.state.patch({ title: 'Guía', linkUrl: 'https://example.com/a' });
    batch.add();
    const second = batch.active();
    second.state.pickKind('link');
    second.state.patch({ title: 'Lectura', linkUrl: 'https://example.com/b' });
    second.state.setAvailability({ kind: 'from', from: '' });
    expect(batch.goTo(2)).toBe(true);

    select(batch, first.id);
    expect(batch.goTo(3)).toBe(false);
    expect(batch.active().id).toBe(second.id);
    expect(batch.state.step()).toBe(2);
    expect(batch.state.availabilityErrorsShown()).toBe(true);
  });

  it('marks the step where a multi-step jump stops as reached', () => {
    const batch = batchWith();
    batch.state.pickKind('link');
    batch.state.patch({ title: 'Guía', linkUrl: 'https://example.com/a' });
    batch.state.setAvailability({ kind: 'from', from: '' });

    expect(batch.state.reached()).toBe(1);
    expect(batch.goTo(3)).toBe(false);
    expect(batch.state.step()).toBe(2);
    expect(batch.state.reached()).toBe(2);
  });

  it('gives every resource, in order, with its own settings once all are valid', () => {
    const batch = batchWith();
    batch.state.pickKind('link');
    batch.state.patch({ title: 'Guía', linkUrl: 'https://example.com/a' });
    batch.add();
    batch.state.pickKind('link');
    batch.state.patch({ title: 'Lectura', linkUrl: 'https://example.com/b' });

    const items = batch.submission();
    expect(items?.map(item => item.draft.title)).toEqual(['Guía', 'Lectura']);
    expect(items?.every(item => item.file === null)).toBe(true);
    expect(items?.[0].availability.kind).toBe('always');
  });

  it('gives each resource its own availability and requirement in the submission', () => {
    const batch = batchWith();
    batch.state.pickKind('link');
    batch.state.patch({ title: 'Guía', linkUrl: 'https://example.com/a' });
    batch.state.setAvailability({ kind: 'from', from: '2026-11-20' });
    batch.state.setRequirementKind('none');
    batch.add();
    batch.state.pickKind('link');
    batch.state.patch({ title: 'Lectura', linkUrl: 'https://example.com/b' });

    const items = batch.submission();
    expect(items?.map(item => item.availability.kind)).toEqual(['from', 'always']);
    expect(items?.map(item => item.requirement.kind)).toEqual(['none', 'order']);
  });

  it('seeds the availability and requirement of the edited resource', () => {
    const batch = batchWith();
    batch.seed(
      { ...batch.state.draft(), kind: 'link', title: 'Guía', linkUrl: 'https://example.com/a' },
      { kind: 'from', from: '2026-11-20' } as never,
      { kind: 'order', picked: [] } as never,
    );
    expect(batch.state.availability().kind).toBe('from');
    expect(batch.state.requirement().kind).toBe('order');
    const items = batch.submission();
    expect(items?.[0].availability.kind).toBe('from');
    expect(items?.[0].requirement.kind).toBe('order');
  });

  it('lets the edit of a file go on without uploading another one', () => {
    const batch = batchWith();
    batch.seed(
      { ...batch.state.draft(), kind: 'file', title: 'Guía de lectura', file: null },
      { kind: 'always' } as never,
      { kind: 'none', picked: [] } as never,
    );

    expect(batch.state.contentValid()).toBe(true);
    expect(batch.goTo(2)).toBe(true);
    expect(batch.state.step()).toBe(2);
  });

  it('gives no submission while a resource is not valid', () => {
    const batch = batchWith();
    batch.add();
    expect(batch.submission()).toBeNull();
  });

  it('drops what each resource keeps from other kinds when asked', () => {
    const batch = batchWith();
    batch.state.patch({ title: 'Texto' });
    batch.state.pickKind('text');
    batch.state.patch({ markdown: '# Hola' });
    batch.state.pickKind('link');
    batch.state.patch({ linkUrl: 'https://example.com' });

    expect(batch.leftovers()).toEqual([
      expect.objectContaining({ kinds: ['text'], title: 'Texto' }),
    ]);
    batch.discardLeftovers();

    expect(batch.state.draft().markdown).toBe('');
    expect(batch.state.draft().linkUrl).toBe('https://example.com');
    expect(batch.leftovers()).toEqual([]);
  });

  it('reads a file name as a title the way the boceto does', () => {
    expect(titleFromFileName('apunte-unidad-2.pdf')).toBe('Apunte unidad 2');
    expect(titleFromFileName('clase_practica_2.pptx')).toBe('Clase practica 2');
  });
});

/** Selects a resource of the batch by its id, as the list does. */
function select(batch: ResourceBatchState, id: number): void {
  batch.select(id);
}

describe('ResourceBatchState: the order', () => {
  function threeLinks(): ResourceBatchState {
    const batch = batchWith();
    batch.add();
    batch.add();
    batch.items().forEach((entry, index) => {
      entry.state.pickKind('link');
      entry.state.patch({ title: `Recurso ${index + 1}`, linkUrl: 'https://example.com/a' });
    });
    return batch;
  }

  const titles = (batch: ResourceBatchState): string[] =>
    batch.items().map(entry => entry.state.draft().title);

  it('moves a resource to the place it was dropped and keeps the selection', () => {
    const batch = threeLinks();
    batch.select(batch.items()[0].id);

    expect(batch.reorder(0, 2)).toBe(2);

    expect(titles(batch)).toEqual(['Recurso 2', 'Recurso 3', 'Recurso 1']);
    expect(batch.active().state.draft().title).toBe('Recurso 1');
  });

  it('shifts a resource up or down and stops at both ends', () => {
    const batch = threeLinks();
    const [first, , last] = batch.items();

    expect(batch.shift(first.id, -1)).toBeNull();
    expect(batch.shift(last.id, 1)).toBeNull();
    expect(batch.shift(last.id, -1)).toBe(1);

    expect(titles(batch)).toEqual(['Recurso 1', 'Recurso 3', 'Recurso 2']);
  });

  it('ignores a drop in the same place or outside the list', () => {
    const batch = threeLinks();

    expect(batch.reorder(1, 1)).toBeNull();
    expect(batch.reorder(0, 5)).toBeNull();
    expect(titles(batch)).toEqual(['Recurso 1', 'Recurso 2', 'Recurso 3']);
  });

  it('hands the resources to the alta in the new order', () => {
    const batch = threeLinks();
    batch.reorder(2, 0);

    const sent = batch.submission();

    expect(sent?.map(item => item.draft.title)).toEqual(['Recurso 3', 'Recurso 1', 'Recurso 2']);
  });
});
