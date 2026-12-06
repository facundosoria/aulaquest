import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ChallengesService } from '../../data-access/challenges.service';
import type { ChallengePreview } from '../../types/challenge-preview';
import { ChallengePreviewPageComponent } from './challenge-preview-page.component';

const PREVIEW: ChallengePreview = {
  challengeId: 'challenge-1',
  title: 'Algoritmos de búsqueda',
  description: 'Implementá una búsqueda binaria.',
  type: 'PRACTICAL',
  difficulty: 'MEDIUM',
  status: 'PUBLISHED',
  currentVersion: 3,
  contentReference: 'content-1',
  dueDate: '2026-11-30T23:59',
  approvalThreshold: 60,
  mandatory: true,
  retries: 2,
  settings: undefined,
  theoreticalContent: null,
};

describe('ChallengePreviewPageComponent', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ChallengePreviewPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        {
          provide: ChallengesService,
          useValue: {
            getChallengePreviewResource: () => ({
              value: signal(PREVIEW),
              isLoading: signal(false),
              error: signal(undefined),
              reload: () => undefined,
            }),
          },
        },
      ],
    });
  });

  it('renders the read-only preview without an attempt action', () => {
    const fixture = TestBed.createComponent(ChallengePreviewPageComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Algoritmos de búsqueda');
    expect(text).toContain('Implementá una búsqueda binaria.');
    expect(text).toContain('Vista previa del desafío');
    expect(text).toContain('no inicia intentos');
    expect(text.toLowerCase()).not.toContain('iniciar intento');
  });
});
