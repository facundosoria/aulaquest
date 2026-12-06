import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { GenericTooltip } from '@2026-p4-fe/ui';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import {
  GenerationMaterialDocument,
  GenerationRequest,
} from '../../data-access/question-generator.models';
import { GenerationDraftSummary } from '../../data-access/question-generator.models';
import { GenerationRequestListComponent } from './generation-request-list.component';

const DOCUMENTS: GenerationMaterialDocument[] = [
  { id: 'd-1', name: 'scrum_manager.pdf', pageCount: 80 },
  { id: 'd-2', name: 'kanban.pdf', pageCount: 20 },
  { id: 'd-3', name: 'historias.pdf', pageCount: 10 },
];

describe('GenerationRequestListComponent', () => {
  let fixture: ComponentFixture<GenerationRequestListComponent>;

  const render = (
    parameters?: Partial<NonNullable<GenerationRequest['parameters']>>,
    documents = DOCUMENTS,
  ): HTMLElement => {
    fixture.componentRef.setInput('requests', [
      {
        id: 'r-1',
        kind: 'THEORY',
        status: 'READY',
        totalQuestions: 7,
        createdAt: '2026-10-10T10:00:00Z',
        parameters,
      },
    ]);
    fixture.componentRef.setInput('documents', documents);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };
  const ids = (...documentIds: string[]): { documentId: string }[] =>
    documentIds.map(documentId => ({ documentId }));

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(GenerationRequestListComponent);
  });

  it('shows the title and the material as plain text, with no tooltip and no stop for the keyboard', () => {
    const host = render({ focusTopic: 'Ceremonias de Scrum', documents: ids('d-1') });

    expect(fixture.debugElement.query(By.directive(GenericTooltip))).toBeNull();
    for (const selector of ['.reference', '.material']) {
      expect(host.querySelector(selector)?.hasAttribute('tabindex')).toBe(false);
      expect(host.querySelector(selector)?.hasAttribute('title')).toBe(false);
    }
  });

  it('names a request by the topic asked for, with its material below', () => {
    const host = render({
      focusTopic: 'Ceremonias de Scrum',
      documents: ids('d-1'),
    });

    expect(host.querySelector('.reference')?.textContent?.trim()).toBe('Ceremonias de Scrum');
    expect(host.querySelector('.material')?.textContent).toContain('scrum_manager.pdf');
  });

  it('names a request without a topic by its only document, without repeating it', () => {
    const host = render({ documents: ids('d-1') });

    expect(host.querySelector('.reference')?.textContent?.trim()).toBe('scrum_manager.pdf');
    expect(host.querySelector('.material')).toBeNull();
  });

  it('says how many more documents a request has', () => {
    const host = render({ documents: ids('d-1', 'd-2', 'd-3') });

    expect(host.querySelector('.reference')?.textContent?.trim()).toBe('scrum_manager.pdf y 2 más');
  });

  it('leaves out a document the material no longer has', () => {
    const host = render({ documents: ids('gone', 'd-2') });

    expect(host.querySelector('.reference')?.textContent?.trim()).toBe('kanban.pdf');
  });

  it('keeps the count alone when nothing says what the request was about', () => {
    const host = render(undefined);

    expect(host.querySelector('.reference')).toBeNull();
    expect(host.querySelector('.title')?.textContent).toContain('7 preguntas');
  });

  it('scrolls a long failure inside the card of the grid, by keyboard too', () => {
    fixture.componentRef.setInput('requests', [
      {
        id: 'r-1',
        kind: 'THEORY',
        status: 'FAILED',
        totalQuestions: 7,
        createdAt: '2026-10-10T10:00:00Z',
      },
    ]);
    fixture.componentRef.setInput('view', 'cards');
    fixture.detectChanges();
    const failure = (fixture.nativeElement as HTMLElement).querySelector('.failure');

    expect(failure?.getAttribute('tabindex')).toBe('0');

    fixture.componentRef.setInput('view', 'list');
    fixture.detectChanges();

    expect(failure?.hasAttribute('tabindex')).toBe(false);
  });

  it('HU92 - says when a draft is being reviewed or already approved', () => {
    const draft = (status: 'IN_REVIEW' | 'APPROVED'): GenerationDraftSummary => ({
      version: 1,
      status,
      counts: { pending: 1, approved: 2, discarded: 0 },
    });
    const ready = {
      id: 'r',
      kind: 'THEORY' as const,
      status: 'READY' as const,
      totalQuestions: 3,
      createdAt: '2026-11-01T00:00:00Z',
    };
    fixture.componentRef.setInput('requests', [
      { ...ready, id: 'a', draft: draft('IN_REVIEW') },
      { ...ready, id: 'b', draft: draft('APPROVED') },
      { ...ready, id: 'c' },
    ]);
    fixture.detectChanges();

    const badges = [
      ...(fixture.nativeElement as HTMLElement).querySelectorAll('generic-badge'),
    ].map(badge => badge.textContent?.trim());
    expect(badges).toEqual(['En revisión', 'Aprobado', 'Listo para revisar']);
  });
});
