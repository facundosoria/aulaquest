import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { SurveyComment } from '../../data-access/survey-comments.models';
import { SurveyCommentsService } from '../../data-access/survey-comments.service';
import { SurveyCommentsComponent } from '../../ui/survey-comments/survey-comments.component';
import { SurveyCommentsBlockComponent } from './survey-comments-block.component';

const COHORT = '3f2b8c1e-5a4d-4e6f-9a7b-1c2d3e4f5a6b';
const OTHER_COHORT = '9a1d4e2f-7b6c-4a8d-8e5f-2b3c4d5e6f7a';

describe('SurveyCommentsBlockComponent', () => {
  let fixture: ComponentFixture<SurveyCommentsBlockComponent>;
  let service: {
    comments: ReturnType<typeof signal<SurveyComment[]>>;
    hasError: ReturnType<typeof signal<boolean>>;
    hasLoaded: ReturnType<typeof signal<boolean>>;
    isTruncated: ReturnType<typeof signal<boolean>>;
    reportedTotal: ReturnType<typeof signal<number | null>>;
    load: ReturnType<typeof vi.fn>;
    retry: ReturnType<typeof vi.fn>;
  };

  const block = (): SurveyCommentsComponent =>
    fixture.debugElement.query(By.directive(SurveyCommentsComponent))
      .componentInstance as SurveyCommentsComponent;

  beforeEach(async () => {
    service = {
      comments: signal<SurveyComment[]>([]),
      hasError: signal(false),
      hasLoaded: signal(false),
      isTruncated: signal(false),
      reportedTotal: signal<number | null>(null),
      load: vi.fn(),
      retry: vi.fn(),
    };
    await TestBed.configureTestingModule({
      imports: [SurveyCommentsBlockComponent],
      providers: [provideSpanishI18n()],
    })
      .overrideComponent(SurveyCommentsBlockComponent, {
        set: { providers: [{ provide: SurveyCommentsService, useValue: service }] },
      })
      .compileComponents();

    fixture = TestBed.createComponent(SurveyCommentsBlockComponent);
    fixture.componentRef.setInput('cohortId', COHORT);
    fixture.detectChanges();
  });

  it('reads the comments of its cohort as soon as it shows', () => {
    expect(service.load).toHaveBeenCalledExactlyOnceWith(COHORT);
  });

  it('starts over with the new cohort when the course picked changes', () => {
    fixture.componentRef.setInput('cohortId', OTHER_COHORT);
    fixture.detectChanges();

    expect(service.load).toHaveBeenCalledTimes(2);
    expect(service.load).toHaveBeenLastCalledWith(OTHER_COHORT);
  });

  it('gives the comments block what the service has read', () => {
    service.comments.set([{ questionText: '¿Qué mejorarías?', text: 'Más ejemplos.' }]);
    service.hasLoaded.set(true);
    service.isTruncated.set(true);
    service.reportedTotal.set(27);
    fixture.detectChanges();

    expect(block().comments()).toEqual([
      { questionText: '¿Qué mejorarías?', text: 'Más ejemplos.' },
    ]);
    expect(block().loaded()).toBe(true);
    expect(block().truncated()).toBe(true);
    expect(block().reportedTotal()).toBe(27);
  });

  it('asks the service for a retry when the block does', () => {
    block().retry.emit();

    expect(service.retry).toHaveBeenCalledOnce();
  });
});
