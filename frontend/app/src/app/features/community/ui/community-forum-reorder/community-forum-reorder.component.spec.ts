import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { GenericReorderList } from '@2026-p4-fe/ui';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { Forum } from '../../data-access/community.models';
import { CommunityForumReorderComponent } from './community-forum-reorder.component';

describe('CommunityForumReorderComponent', () => {
  let component: CommunityForumReorderComponent;
  let fixture: ComponentFixture<CommunityForumReorderComponent>;

  const forum = (id: string, title: string, isArchived = false): Forum => ({
    id,
    cohortId: 'cohort-1',
    title,
    description: null,
    displayOrder: 0,
    isOfficial: true,
    isArchived,
    createdByUserId: 'u-1',
    createdAt: '2026-10-19T00:00:00Z',
  });

  const forums: Forum[] = [
    forum('f-1', 'General'),
    forum('f-2', 'Dudas TP'),
    forum('f-3', 'Foro viejo', true),
  ];

  const dictionary: Record<string, string> = {
    'community.forums.archivedBadge': 'Archivado',
    'community.forums.reorder.listAria': 'Orden de los foros',
    'community.forums.reorder.handleAria':
      'Reordenar {{ title }}, posición {{ position }} de {{ total }}',
    'community.forums.reorder.upAria': 'Subir {{ title }}',
    'community.forums.reorder.downAria': 'Bajar {{ title }}',
    'community.forums.reorder.moved': '{{ title }} movido a {{ position }} de {{ total }}',
    'community.forums.reorder.grabbed': 'Tomado {{ title }}, {{ position }} de {{ total }}',
    'community.forums.reorder.dropped': 'Soltado {{ title }} en {{ position }} de {{ total }}',
    'community.forums.reorder.cancelled': 'Cancelado {{ title }}',
  };

  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const kit = (): GenericReorderList =>
    fixture.debugElement.query(By.directive(GenericReorderList))
      .componentInstance as GenericReorderList;
  const rows = (): HTMLElement[] =>
    Array.from(root().querySelectorAll<HTMLElement>('.tpi-reorder-item'));
  const labels = (): (string | undefined)[] =>
    rows().map(row => row.querySelector('.tpi-item-label')?.textContent?.trim());
  const button = (row: number, selector: string): HTMLButtonElement | null =>
    rows()[row]?.querySelector<HTMLButtonElement>(selector) ?? null;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CommunityForumReorderComponent],
      providers: [provideFakeI18n(dictionary)],
    }).compileComponents();

    fixture = TestBed.createComponent(CommunityForumReorderComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('forums', forums);
    fixture.detectChanges();
  });

  it('renders the kit reorder list instead of building its own controls', () => {
    expect(root().querySelector('generic-reorder-list')).not.toBeNull();
    expect(root().querySelector('[cdkDrag], .cdk-drag')).toBeNull();
    expect(rows()).toHaveLength(3);
  });

  it('gives the kit one item per forum, in order, archived ones included', () => {
    expect(
      kit()
        .items()
        .map(item => item.id),
    ).toEqual(['f-1', 'f-2', 'f-3']);
    expect(
      kit()
        .items()
        .map(item => item.label),
    ).toEqual(['General', 'Dudas TP', 'Foro viejo']);
    expect(labels()).toEqual(['General', 'Dudas TP', 'Foro viejo']);
  });

  it('says an archived forum is archived in its description, and only that one', () => {
    expect(
      kit()
        .items()
        .map(item => item.description),
    ).toEqual([undefined, undefined, 'Archivado']);
    expect(rows()[2].querySelector('.tpi-item-desc')?.textContent?.trim()).toBe('Archivado');
    expect(rows()[0].querySelector('.tpi-item-desc')).toBeNull();
  });

  it('names the list after the dictionary', () => {
    expect(kit().ariaLabel()).toBe('Orden de los foros');
    expect(root().querySelector('ul')?.getAttribute('aria-label')).toBe('Orden de los foros');
  });

  it('passes busy to the kit as disabled', () => {
    expect(kit().disabled()).toBe(false);

    fixture.componentRef.setInput('busy', true);
    fixture.detectChanges();

    expect(kit().disabled()).toBe(true);
    expect(button(0, '.tpi-drag-handle')?.disabled).toBe(true);
    expect(button(1, '.tpi-move-btn')?.disabled).toBe(true);
  });

  it('builds the texts of the kit from the dictionary, with the title and positions', () => {
    const texts = kit().labels();

    expect(texts.reorder?.('General', 1, 3)).toBe('Reordenar General, posición 1 de 3');
    expect(texts.moveUp?.('General')).toBe('Subir General');
    expect(texts.moveDown?.('General')).toBe('Bajar General');
    expect(texts.moved?.('General', 2, 3)).toBe('General movido a 2 de 3');
    expect(texts.grabbed?.('General', 1, 3)).toBe('Tomado General, 1 de 3');
    expect(texts.dropped?.('General', 2, 3)).toBe('Soltado General en 2 de 3');
    expect(texts.cancelled?.('General')).toBe('Cancelado General');
  });

  it('shows those texts as the accessible names of the controls', () => {
    expect(button(1, '.tpi-drag-handle')?.getAttribute('aria-label')).toBe(
      'Reordenar Dudas TP, posición 2 de 3',
    );
    expect(button(1, '.tpi-move-btn')?.getAttribute('aria-label')).toBe('Subir Dudas TP');
    expect(rows()[1].querySelectorAll('.tpi-move-btn')[1].getAttribute('aria-label')).toBe(
      'Bajar Dudas TP',
    );
  });

  it('emits the full ordered id list when a forum is moved down', () => {
    const spy = vi.fn();
    component.orderChanged.subscribe(spy);

    rows()[0].querySelectorAll<HTMLButtonElement>('.tpi-move-btn')[1].click();

    expect(spy).toHaveBeenCalledTimes(1);
    expect(spy).toHaveBeenCalledWith(['f-2', 'f-1', 'f-3']);
  });

  it('emits the full ordered id list, archived included, when a forum is moved up', () => {
    const spy = vi.fn();
    component.orderChanged.subscribe(spy);

    button(2, '.tpi-move-btn')?.click();

    expect(spy).toHaveBeenCalledWith(['f-1', 'f-3', 'f-2']);
  });

  it('emits nothing while busy', () => {
    fixture.componentRef.setInput('busy', true);
    fixture.detectChanges();
    const spy = vi.fn();
    component.orderChanged.subscribe(spy);

    rows()[0].querySelectorAll<HTMLButtonElement>('.tpi-move-btn')[1].click();

    expect(spy).not.toHaveBeenCalled();
  });

  it('follows the list the parent gives next: the new order, the server one, or a rollback', () => {
    const optimistic = [forums[1], forums[0], forums[2]];

    fixture.componentRef.setInput('forums', optimistic);
    fixture.detectChanges();
    expect(labels()).toEqual(['Dudas TP', 'General', 'Foro viejo']);

    // A rollback hands back the list that was there before: it is a different array than the
    // optimistic one, so the kit copies it again.
    fixture.componentRef.setInput('forums', forums);
    fixture.detectChanges();
    expect(labels()).toEqual(['General', 'Dudas TP', 'Foro viejo']);
  });

  it('puts back the order the parent keeps when it does not apply a move', () => {
    rows()[0].querySelectorAll<HTMLButtonElement>('.tpi-move-btn')[1].click();
    fixture.detectChanges();
    expect(labels()).toEqual(['Dudas TP', 'General', 'Foro viejo']);

    // The parent restores the original array: a new `items` array makes the kit start over.
    fixture.componentRef.setInput('forums', [...forums]);
    fixture.detectChanges();

    expect(labels()).toEqual(['General', 'Dudas TP', 'Foro viejo']);
  });
});
