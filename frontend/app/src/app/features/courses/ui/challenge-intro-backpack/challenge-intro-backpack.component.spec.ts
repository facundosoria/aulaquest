import { CdkDrag, CdkDropList } from '@angular/cdk/drag-drop';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';

import { provideFakeI18n, spanishSubset } from '../../../../core/i18n/i18n-testing';
import type { CourseAccountingRef } from '../../../accounting/data-access/course-accounting.service';
import type {
  AccountingItem,
  CourseAccounting,
} from '../../../accounting/data-access/accounting.models';
import type { BagSlot, ItemFit } from '../../../accounting/data-access/equip-layout';
import type {
  EquipmentSaveRequest,
  EquipmentSaveResult,
} from '../../data-access/challenge-intro-equipment';
import { ChallengeIntroBackpackComponent } from './challenge-intro-backpack.component';

describe('ChallengeIntroBackpackComponent', () => {
  it('shows practical and all-challenges rows and keeps exam eligibility in drag data', () => {
    const item: AccountingItem = {
      id: 'shield',
      name: 'Shield',
      art: { kind: 'shield', tier: 1 },
      scope: 'ALL',
      usableInExams: false,
      quantity: 1,
      instanceIds: ['unit-1'],
      instanceRows: { 'unit-1': 'ALL_CHALLENGES' },
    };
    const course: CourseAccounting = {
      courseId: 'course-1',
      courseName: 'Course',
      backpack: {},
      level: 1,
      coins: 0,
      reservedCoins: 0,
      lives: 1,
      maxLives: 1,
      totalXp: 0,
      currentXp: 0,
      levelXp: 100,
      unlockedItems: [],
      equippedItems: [item],
      reservedItems: [],
    };
    const accounting: CourseAccountingRef = {
      value: signal(course),
      isLoading: signal(false),
      error: signal(undefined),
      accountingError: signal(undefined),
      noCourse: signal(false),
      reload: () => undefined,
      reloadItems: () => undefined,
      applyEquipped: () => undefined,
    };
    TestBed.configureTestingModule({
      imports: [ChallengeIntroBackpackComponent],
      providers: [provideRouter([]), provideFakeI18n(spanishSubset('accounting'))],
    });
    const fixture = TestBed.createComponent(ChallengeIntroBackpackComponent);
    fixture.componentRef.setInput('courseId', 'course-1');
    fixture.componentRef.setInput('returnTo', '/courses/course-1/intro');
    fixture.componentRef.setInput('accounting', accounting);
    const counts: number[] = [];
    fixture.componentInstance.equippedCountChange.subscribe(count => counts.push(count));
    fixture.detectChanges();
    expect(counts).toEqual([1]);
    fixture.componentRef.setInput('active', true);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    const rows = root.querySelectorAll<HTMLElement>('[data-row]');
    expect(Array.from(rows, row => row.dataset['row'])).toEqual(['PRACTICAL', 'ALL_CHALLENGES']);
    const drag = fixture.debugElement.query(By.directive(CdkDrag)).injector.get(CdkDrag) as CdkDrag<
      ItemFit & { from: string; unitId: string }
    >;
    expect(drag.data).toEqual({
      from: 'slot',
      unitId: 'unit-1',
      scope: 'ALL',
      usableInExams: false,
    });
    const drops = fixture.debugElement
      .queryAll(By.directive(CdkDropList))
      .map(element => element.injector.get(CdkDropList) as CdkDropList<BagSlot | undefined>);
    const practical = drops.find(drop => drop.data?.row === 'PRACTICAL');
    const general = drops.find(
      drop => drop.data?.row === 'ALL_CHALLENGES' && drop.data?.index === 1,
    );
    expect(practical?.enterPredicate(drag, practical)).toBe(true);
    expect(general?.enterPredicate(drag, general)).toBe(true);
    drag.data = { ...drag.data, scope: 'PRACTICAL_ONLY' };
    expect(general?.enterPredicate(drag, general)).toBe(false);
  });
});

describe('ChallengeIntroBackpackComponent equipment save', () => {
  const setup = () => {
    const item: AccountingItem = {
      id: 'shield',
      name: 'Shield',
      art: { kind: 'shield', tier: 1 },
      scope: 'ALL',
      usableInExams: false,
      quantity: 1,
      instanceIds: ['unit-1'],
      instanceRows: { 'unit-1': 'PRACTICAL' },
    };
    const course = {
      courseId: 'course-1',
      courseName: 'Course',
      backpack: {},
      level: 1,
      coins: 0,
      reservedCoins: 0,
      lives: 1,
      maxLives: 1,
      totalXp: 0,
      currentXp: 0,
      levelXp: 100,
      unlockedItems: [],
      equippedItems: [item],
      reservedItems: [],
    } satisfies CourseAccounting;
    const accounting: CourseAccountingRef = {
      value: signal(course),
      isLoading: signal(false),
      error: signal(undefined),
      accountingError: signal(undefined),
      noCourse: signal(false),
      reload: () => undefined,
      reloadItems: () => undefined,
      applyEquipped: () => undefined,
    };
    TestBed.configureTestingModule({
      imports: [ChallengeIntroBackpackComponent],
      providers: [provideRouter([]), provideFakeI18n(spanishSubset('accounting'))],
    });
    const fixture = TestBed.createComponent(ChallengeIntroBackpackComponent);
    fixture.componentRef.setInput('courseId', 'course-1');
    fixture.componentRef.setInput('returnTo', '/courses/course-1/intro');
    fixture.componentRef.setInput('accounting', accounting);
    fixture.componentRef.setInput('active', true);
    const requests: EquipmentSaveRequest[] = [];
    fixture.componentInstance.equipmentSave.subscribe(request => requests.push(request));
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const slotButton = () => root.querySelector<HTMLButtonElement>('button.slot-action');
    const savedChips = () => root.querySelectorAll('.saved-chip').length;
    return { fixture, requests, slotButton, savedChips, root };
  };

  it('asks the page to store the layout without the removed unit and waits for the answer', () => {
    const { fixture, requests, slotButton, savedChips, root } = setup();

    slotButton()!.click();
    fixture.detectChanges();

    expect(requests).toEqual([{ id: 1, courseId: 'course-1', items: [] }]);
    expect(slotButton()).toBeNull();
    expect(savedChips()).toBe(1);
    expect(root.querySelector('.compartments')!.getAttribute('aria-busy')).toBe('true');

    fixture.componentRef.setInput('saveResult', {
      id: 1,
      courseId: 'course-1',
      accepted: true,
      errorKey: null,
    } satisfies EquipmentSaveResult);
    fixture.detectChanges();

    expect(root.querySelector('.compartments')!.getAttribute('aria-busy')).toBe('false');
    expect(savedChips()).toBe(1);
    expect(root.querySelector('.error')).toBeNull();
  });

  it('puts the layout back and shows the error when the page reports a refusal', () => {
    const { fixture, requests, slotButton, savedChips, root } = setup();

    slotButton()!.click();
    fixture.detectChanges();
    fixture.componentRef.setInput('saveResult', {
      id: requests[0].id,
      courseId: 'course-1',
      accepted: false,
      errorKey: 'accounting.inventory.saveRejected',
    } satisfies EquipmentSaveResult);
    fixture.detectChanges();

    expect(slotButton()).not.toBeNull();
    expect(savedChips()).toBe(0);
    expect(root.querySelector('.error')).not.toBeNull();
    expect(root.querySelector('.compartments')!.getAttribute('aria-busy')).toBe('false');
  });

  it('ignores an answer that does not belong to the pending request', () => {
    const { fixture, slotButton, root } = setup();

    slotButton()!.click();
    fixture.detectChanges();
    fixture.componentRef.setInput('saveResult', {
      id: 99,
      courseId: 'course-1',
      accepted: false,
      errorKey: 'accounting.inventory.saveRejected',
    } satisfies EquipmentSaveResult);
    fixture.detectChanges();

    expect(root.querySelector('.compartments')!.getAttribute('aria-busy')).toBe('true');
    expect(root.querySelector('.error')).toBeNull();
  });

  it('builds the full-inventory link from the returnTo input', () => {
    const { root } = setup();
    const link = root.querySelector<HTMLAnchorElement>('[data-testid="intro-backpack-full"]')!;
    expect(link.getAttribute('href')).toContain('returnTo=%2Fcourses%2Fcourse-1%2Fintro');
  });

  it('formats tooltip for not-activated and activated TTL items', () => {
    const { fixture } = setup();
    const comp = fixture.componentInstance as unknown as { tip: (item: AccountingItem) => string };
    const notActivatedItem: AccountingItem = {
      id: 'boost',
      name: 'Poción de XP',
      art: { kind: 'xp-boost', tier: 1 },
      scope: 'ALL',
      quantity: 1,
      durationMinutes: 30,
      expiresAt: null,
    };
    expect(comp.tip(notActivatedItem)).toBe(
      'Poción de XP: Se activa al equiparlo · dura 30 minutos',
    );

    const activatedItem: AccountingItem = {
      ...notActivatedItem,
      expiresAt: '2026-11-22T18:00:00Z',
    };
    expect(comp.tip(activatedItem)).toContain('Poción de XP: Vence');
  });
});
