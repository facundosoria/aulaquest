import { Component, input, output, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { describe, it, expect, vi } from 'vitest';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  CourseAccountingService,
  type CourseAccountingRef,
} from '../../../accounting/data-access/course-accounting.service';
import { AccountingApiService } from '../../../accounting/data-access/accounting-http/accounting-api.service';
import { COURSES_FIXTURE } from '../../../accounting/data-access/accounting.fixtures';
import type { CourseAccounting } from '../../../accounting/data-access/accounting.models';
import { EconomyInventoryComponent } from '../../../accounting/ui/economy-inventory/economy-inventory.component';
import { MenuEquipmentComponent } from './menu-equipment.component';

@Component({ selector: 'app-economy-inventory', template: '' })
class SuitcaseStub {
  readonly course = input.required<CourseAccounting>();
  readonly menuLayout = input(false);
  readonly saving = input(false);
  readonly saveError = input<string | null>(null);
  readonly selectionChange = output<string[]>();
}

describe('MenuEquipmentComponent', () => {
  it('uses the active course and passes its real equipped items to the shared suitcase', () => {
    let selected: () => string | undefined = () => undefined;
    const value = signal<CourseAccounting | undefined>(COURSES_FIXTURE[0]);
    const error = signal<unknown>(undefined);
    const reload = vi.fn();
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        {
          provide: CourseAccountingService,
          useValue: {
            courseAccounting: (course: () => string | undefined): CourseAccountingRef => {
              selected = course;
              return {
                value,
                error,
                accountingError: signal(undefined),
                noCourse: signal(false),
                isLoading: signal(false),
                reload,
                applyEquipped: vi.fn(),
                reloadItems: vi.fn(),
              };
            },
          },
        },
        { provide: AccountingApiService, useValue: {} },
      ],
    });
    TestBed.overrideComponent(MenuEquipmentComponent, {
      remove: { imports: [EconomyInventoryComponent] },
      add: { imports: [SuitcaseStub] },
    });
    const fixture = TestBed.createComponent(MenuEquipmentComponent);
    fixture.componentRef.setInput('courseId', 'course-a');
    fixture.detectChanges();
    expect(selected()).toBe('course-a');
    const suitcase = fixture.debugElement.query(By.directive(SuitcaseStub))
      .componentInstance as SuitcaseStub;
    expect(suitcase.course()).toBe(COURSES_FIXTURE[0]);
    expect(suitcase.menuLayout()).toBe(true);
    fixture.componentRef.setInput('courseId', 'course-b');
    value.set(COURSES_FIXTURE[1]);
    fixture.detectChanges();
    expect(selected()).toBe('course-b');
    expect(suitcase.course()).toBe(COURSES_FIXTURE[1]);
    error.set(new Error('offline'));
    fixture.detectChanges();
    expect(fixture.debugElement.query(By.directive(SuitcaseStub))).toBeNull();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-error-state [role=alert]'),
    ).not.toBeNull();
    (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('button')?.click();
    expect(reload).toHaveBeenCalledOnce();
    TestBed.resetTestingModule();
  });

  it('keeps the inventory on screen while its items reload, so nothing the student chose is lost', () => {
    const loading = signal(false);
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        {
          provide: CourseAccountingService,
          useValue: {
            courseAccounting: (): CourseAccountingRef => ({
              value: signal(COURSES_FIXTURE[0]),
              error: signal(undefined),
              accountingError: signal(undefined),
              noCourse: signal(false),
              isLoading: loading,
              reload: vi.fn(),
              applyEquipped: vi.fn(),
              reloadItems: vi.fn(),
            }),
          },
        },
        { provide: AccountingApiService, useValue: {} },
      ],
    });
    TestBed.overrideComponent(MenuEquipmentComponent, {
      remove: { imports: [EconomyInventoryComponent] },
      add: { imports: [SuitcaseStub] },
    });
    const fixture = TestBed.createComponent(MenuEquipmentComponent);
    fixture.componentRef.setInput('courseId', 'course-a');
    fixture.detectChanges();
    const before: unknown = fixture.debugElement.query(
      By.directive(SuitcaseStub),
    ).componentInstance;

    loading.set(true);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).querySelector('generic-spinner')).toBeNull();
    expect(fixture.debugElement.query(By.directive(SuitcaseStub)).componentInstance).toBe(before);
    TestBed.resetTestingModule();
  });

  it('shows an empty-course message after enrollments resolve without the active course', () => {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        {
          provide: CourseAccountingService,
          useValue: {
            courseAccounting: (): CourseAccountingRef => ({
              value: signal(undefined),
              error: signal(undefined),
              accountingError: signal(undefined),
              noCourse: signal(true),
              isLoading: signal(false),
              reload: vi.fn(),
              applyEquipped: vi.fn(),
              reloadItems: vi.fn(),
            }),
          },
        },
        { provide: AccountingApiService, useValue: {} },
      ],
    });
    TestBed.overrideComponent(MenuEquipmentComponent, {
      remove: { imports: [EconomyInventoryComponent] },
      add: { imports: [SuitcaseStub] },
    });
    const fixture = TestBed.createComponent(MenuEquipmentComponent);
    fixture.componentRef.setInput('courseId', 'course-a');
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'No estás inscripto en este curso.',
    );
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-spinner')).toBeNull();
    expect((fixture.nativeElement as HTMLElement).querySelector('app-error-state')).toBeNull();
  });
});
