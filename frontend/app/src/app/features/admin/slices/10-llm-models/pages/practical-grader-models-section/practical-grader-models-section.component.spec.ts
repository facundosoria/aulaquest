import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import { ToastService } from '../../../../../../core/services/toast.service';
import {
  FakeHttpResource,
  fakeHttpResource,
} from '../../../09-llm-providers/data-access/fake-resource.testing';
import { GROQ_CARD } from '../../../09-llm-providers/data-access/llm-provider.fixture';
import { LlmProvidersService } from '../../../09-llm-providers/data-access/llm-providers.service';
import { PracticalGraderModelsAnswer } from '../../data-access/practical-grader-models.models';
import { PracticalGraderModelsService } from '../../data-access/practical-grader-models.service';
import { PracticalGraderModelsSectionComponent } from './practical-grader-models-section.component';

describe('PracticalGraderModelsSectionComponent', () => {
  let fixture: ComponentFixture<PracticalGraderModelsSectionComponent>;
  let section: PracticalGraderModelsSectionComponent;
  let saved: FakeHttpResource<PracticalGraderModelsAnswer>;
  let api: { resource: ReturnType<typeof vi.fn>; save: ReturnType<typeof vi.fn> };
  let toast: { success: ReturnType<typeof vi.fn>; error: ReturnType<typeof vi.fn> };
  let cards: FakeHttpResource<readonly unknown[]>;

  function render(list: PracticalGraderModelsAnswer = []): HTMLElement {
    saved = fakeHttpResource<PracticalGraderModelsAnswer>(list);
    api = { resource: vi.fn(() => saved), save: vi.fn(() => of([])) };
    toast = { success: vi.fn(), error: vi.fn() };
    cards = fakeHttpResource<readonly unknown[]>([GROQ_CARD]);
    TestBed.configureTestingModule({
      imports: [PracticalGraderModelsSectionComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: PracticalGraderModelsService, useValue: api },
        {
          provide: LlmProvidersService,
          useValue: { cardsResource: vi.fn(() => cards) },
        },
        { provide: PermissionsService, useValue: { can: () => true } },
        { provide: ToastService, useValue: toast },
      ],
    });
    fixture = TestBed.createComponent(PracticalGraderModelsSectionComponent);
    section = fixture.componentInstance;
    fixture.detectChanges();
    TestBed.tick();
    return fixture.nativeElement as HTMLElement;
  }

  it('marks a model as admitted for grading and saves the list', () => {
    render();
    const key = 'openai-compatible::llama-3.3-70b-versatile';

    section.toggle(key, true);
    fixture.detectChanges();
    expect(section.dirty()).toBe(true);
    section.save();

    expect(api.save).toHaveBeenCalledWith([
      { providerKey: 'openai-compatible', modelId: 'llama-3.3-70b-versatile' },
    ]);
    expect(saved.reload).toHaveBeenCalled();
    expect(toast.success).toHaveBeenCalled();
  });

  it('reads the catalog again when the functions panel registers a model', () => {
    render();

    section.reloadCards();

    expect(cards.reload).toHaveBeenCalledTimes(1);
    expect(saved.reload).not.toHaveBeenCalled();
  });

  it('explains that an empty list admits any model', () => {
    const host = render();

    const text = host.textContent ?? '';
    expect(section.admitsAny()).toBe(true);
    expect(text).toContain('cualquier modelo');
    expect(host.querySelectorAll('.grader-row').length).toBe(2);
  });
});
