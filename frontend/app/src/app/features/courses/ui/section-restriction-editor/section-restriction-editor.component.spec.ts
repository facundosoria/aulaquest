import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  MAX_RESTRICTION_CONDITIONS,
  SectionRestrictionConfiguration,
} from '../../data-access/course-section.models';
import { SectionRestrictionEditorComponent } from './section-restriction-editor.component';

describe('SectionRestrictionEditorComponent', () => {
  let fixture: ComponentFixture<SectionRestrictionEditorComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
      imports: [SectionRestrictionEditorComponent],
    }).compileComponents();
    fixture = TestBed.createComponent(SectionRestrictionEditorComponent);
    fixture.componentRef.setInput('sectionTitle', 'Unidad 1');
    fixture.componentRef.setInput('configuration', {
      operator: 'ALL',
      onUnmet: 'LOCKED',
      conditions: [],
    } satisfies SectionRestrictionConfiguration);
    fixture.componentRef.setInput('availableGroups', [
      {
        id: '11111111-1111-4111-8111-111111111111',
        courseCohortId: '11111111-1111-4111-8111-111111111111',
        name: 'Comisión 2W2',
      },
    ]);
    fixture.componentRef.setInput('availableSections', [
      {
        id: '7aa28d82-c436-48e1-8181-c530ec214f89',
        courseCohortId: '11111111-1111-4111-8111-111111111111',
        title: 'Introducción',
        orderIndex: 0,
        isVisible: true,
        isActive: true,
        activeActivityCount: 2,
      },
    ]);
    fixture.detectChanges();
  });

  it('explains the restrictions and their conditions next to each heading, not inside it', () => {
    const host = fixture.nativeElement as HTMLElement;
    const labels = Array.from(
      host.querySelectorAll<HTMLButtonElement>('app-help-hint button[aria-haspopup]'),
    ).map(button => button.getAttribute('aria-label'));

    expect(labels).toEqual(['Ayuda: Restricciones de acceso', 'Ayuda: Condiciones']);
    expect(host.querySelector('h2 app-help-hint, h3 app-help-hint')).toBeNull();
  });

  it('calls the group condition a group, the same word the Groups tab and its help use', () => {
    const host = fixture.nativeElement as HTMLElement;
    const text = host.textContent ?? '';

    expect(text).toContain('+ Grupo');
    expect(text).not.toContain('Comisión');
  });

  it('stops at the conditions the service accepts in one set (issue #2288)', () => {
    const component = fixture.componentInstance;
    for (let index = 0; index <= MAX_RESTRICTION_CONDITIONS; index++)
      component.addCondition('DATE');
    fixture.detectChanges();

    expect(component.conditions().length).toBe(MAX_RESTRICTION_CONDITIONS);
    const host = fixture.nativeElement as HTMLElement;
    const addButtons = Array.from(host.querySelectorAll<HTMLButtonElement>('.add-actions button'));
    expect(addButtons.length).toBe(3);
    expect(addButtons.every(button => button.disabled)).toBe(true);
  });

  it('validates that a date condition has at least one boundary', () => {
    const component = fixture.componentInstance;
    component.addCondition('DATE');
    component.updateDate(component.conditions()[0].clientId, 'from', '');
    component.submit();

    expect(component.validationError()).toContain('apertura, cierre o ambos');
  });

  it('opens a new date condition now and leaves its end empty', () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    try {
      vi.setSystemTime(new Date(2026, 10, 3, 10, 15, 30));
      const component = fixture.componentInstance;
      component.addCondition('DATE');
      const condition = component.conditions()[0];

      expect(component.toLocalValue(condition.from)).toBe('2026-11-03T10:16');
      expect(condition.from).toMatch(/^2026-11-03T10:16:00[+-]\d{2}:\d{2}$/);
      expect(condition.until).toBeUndefined();
      component.submit();
      expect(component.validationError()).toBe('');
    } finally {
      vi.useRealTimers();
    }
  });

  it('keeps the dates of a date condition that was already saved', () => {
    fixture.componentRef.setInput('configuration', {
      operator: 'ALL',
      onUnmet: 'LOCKED',
      conditions: [{ type: 'DATE', until: '2026-12-01T18:00:00-03:00' }],
    } satisfies SectionRestrictionConfiguration);
    TestBed.tick();
    const condition = fixture.componentInstance.conditions()[0];

    expect(condition.from).toBeUndefined();
    expect(condition.until).toBe('2026-12-01T18:00:00-03:00');
  });

  it('uses clear combination labels without boolean terminology', () => {
    const component = fixture.componentInstance;
    const compiled = fixture.nativeElement as HTMLElement;

    expect(component.operatorOptions().map(option => option.label)).toEqual(['Todas', 'Alguna']);
    expect(compiled.textContent).not.toContain('Cómo se evalúa');
    expect(compiled.textContent).not.toContain('(AND)');
    expect(compiled.textContent).not.toContain('(OR)');
  });

  it('emits the exact backend contract with an explicit UTC offset', () => {
    const component = fixture.componentInstance;
    const saved = vi.fn<(configuration: SectionRestrictionConfiguration) => void>();
    component.saved.subscribe(saved);
    component.addCondition('DATE');
    const condition = component.conditions()[0];
    component.updateDate(condition.clientId, 'from', '2026-10-01T09:00');
    component.setOperator('ANY');
    component.setOnUnmet('HIDDEN');
    component.submit();

    expect(saved).toHaveBeenCalledTimes(1);
    const payload = saved.mock.calls[0][0];
    expect(payload.operator).toBe('ANY');
    expect(payload.onUnmet).toBe('HIDDEN');
    expect(payload.conditions[0].from).toMatch(/2026-10-01T09:00:00[+-]\d{2}:\d{2}/);
    expect('clientId' in payload.conditions[0]).toBe(false);
  });

  it('rejects malformed group identifiers', () => {
    const component = fixture.componentInstance;
    component.addCondition('GROUP');
    component.updateGroup(component.conditions()[0].clientId, 'not-a-uuid');
    component.submit();

    expect(component.validationError()).toContain('Elegí un grupo');
  });

  it('emits a group restriction selected from the current cohort groups', () => {
    const component = fixture.componentInstance;
    const saved = vi.fn<(configuration: SectionRestrictionConfiguration) => void>();
    component.saved.subscribe(saved);
    component.addCondition('GROUP');
    component.updateGroup(
      component.conditions()[0].clientId,
      '11111111-1111-4111-8111-111111111111',
    );

    component.submit();

    expect(saved).toHaveBeenCalledWith({
      operator: 'ALL',
      onUnmet: 'LOCKED',
      conditions: [
        {
          type: 'GROUP',
          cohortGroupId: '11111111-1111-4111-8111-111111111111',
        },
      ],
    });
  });

  it('rejects a group restriction outside the available cohort groups', () => {
    const component = fixture.componentInstance;
    component.addCondition('GROUP');
    component.updateGroup(
      component.conditions()[0].clientId,
      '22222222-2222-4222-8222-222222222222',
    );

    component.submit();

    expect(component.validationError()).toContain('activo y pertenecer a este curso');
  });

  it('keeps a persisted inactive group restriction when saving unrelated changes', () => {
    const persistedGroupId = '22222222-2222-4222-8222-222222222222';
    const saved = vi.fn<(configuration: SectionRestrictionConfiguration) => void>();
    fixture.componentInstance.saved.subscribe(saved);
    fixture.componentRef.setInput('availableGroups', []);
    fixture.componentRef.setInput('groupsError', 'No se pudieron cargar los grupos.');
    fixture.componentRef.setInput('configuration', {
      operator: 'ALL',
      onUnmet: 'LOCKED',
      conditions: [{ type: 'GROUP', cohortGroupId: persistedGroupId }],
    } satisfies SectionRestrictionConfiguration);
    TestBed.tick();

    fixture.componentInstance.setOnUnmet('HIDDEN');
    fixture.componentInstance.submit();

    expect(fixture.componentInstance.validationError()).toBe('');
    expect(saved).toHaveBeenCalledWith({
      operator: 'ALL',
      onUnmet: 'HIDDEN',
      conditions: [{ type: 'GROUP', cohortGroupId: persistedGroupId }],
    });
  });

  it('names a configured group or section that is no longer listed without its id', () => {
    const groupId = '22222222-2222-4222-8222-222222222222';
    const sectionId = '33333333-3333-4333-8333-333333333333';
    const component = fixture.componentInstance;

    const group = component.groupOptions(groupId).find(option => option.value === groupId);
    const section = component.sectionOptions(sectionId).find(option => option.value === sectionId);

    expect(group?.label).toBe('Grupo configurado que ya no está disponible');
    expect(section?.label).toBe('Sección configurada que ya no está disponible');
    expect(group?.label).not.toContain('2222');
    expect(section?.label).not.toContain('3333');
  });

  it('still rejects a replacement group that is not active in the cohort', () => {
    const component = fixture.componentInstance;
    fixture.componentRef.setInput('configuration', {
      operator: 'ALL',
      onUnmet: 'LOCKED',
      conditions: [{ type: 'GROUP', cohortGroupId: '22222222-2222-4222-8222-222222222222' }],
    } satisfies SectionRestrictionConfiguration);
    TestBed.tick();

    component.updateGroup(
      component.conditions()[0].clientId,
      '33333333-3333-4333-8333-333333333333',
    );
    component.submit();

    expect(component.validationError()).toContain('activo y pertenecer a este curso');
  });

  it('emits a completed-section prerequisite selected from the current cohort', () => {
    const component = fixture.componentInstance;
    const saved = vi.fn<(configuration: SectionRestrictionConfiguration) => void>();
    component.saved.subscribe(saved);
    component.addCondition('SECTION_COMPLETED');
    const condition = component.conditions()[0];
    component.updateRequiredSection(condition.clientId, '7aa28d82-c436-48e1-8181-c530ec214f89');

    component.submit();

    expect(saved).toHaveBeenCalledWith({
      operator: 'ALL',
      onUnmet: 'LOCKED',
      conditions: [
        {
          type: 'SECTION_COMPLETED',
          requiredSectionId: '7aa28d82-c436-48e1-8181-c530ec214f89',
        },
      ],
    });
  });

  it('rejects a completed-section prerequisite outside the available cohort sections', () => {
    const component = fixture.componentInstance;
    component.addCondition('SECTION_COMPLETED');
    component.updateRequiredSection(
      component.conditions()[0].clientId,
      '22222222-2222-4222-8222-222222222222',
    );

    component.submit();

    expect(component.validationError()).toContain('activa y pertenecer a este curso');
  });

  describe('persisted configuration hydration', () => {
    const savedConfiguration: SectionRestrictionConfiguration = {
      operator: 'ANY',
      onUnmet: 'HIDDEN',
      conditions: [
        { type: 'SECTION_COMPLETED', requiredSectionId: '7aa28d82-c436-48e1-8181-c530ec214f89' },
      ],
    };

    function selectDomValue(label: string): string | undefined {
      const compiled = fixture.nativeElement as HTMLElement;
      const field = Array.from(compiled.querySelectorAll<HTMLElement>('generic-select')).find(
        candidate => candidate.textContent?.includes(label),
      );
      return field?.querySelector('select')?.value;
    }

    function radioDomValue(label: string): string | undefined {
      const compiled = fixture.nativeElement as HTMLElement;
      const group = Array.from(compiled.querySelectorAll<HTMLElement>('generic-radio-group')).find(
        candidate => candidate.textContent?.includes(label),
      );
      return group?.querySelector<HTMLInputElement>('input:checked')?.value;
    }

    it('displays the persisted values once the selects are rendered', () => {
      fixture.componentRef.setInput('configuration', savedConfiguration);
      TestBed.tick();

      expect(radioDomValue('Cómo combinar las condiciones')).toBe('ANY');
      expect(radioDomValue('Si el estudiante no cumple')).toBe('HIDDEN');
      expect(selectDomValue('Sección que debe completar primero')).toBe(
        '7aa28d82-c436-48e1-8181-c530ec214f89',
      );
    });

    it('keeps the persisted prerequisite selected when sections finish loading afterwards', () => {
      fixture.componentRef.setInput('configuration', savedConfiguration);
      fixture.componentRef.setInput('availableSections', []);
      fixture.componentRef.setInput('sectionsLoading', true);
      TestBed.tick();

      expect(selectDomValue('Sección que debe completar primero')).toBe(
        '7aa28d82-c436-48e1-8181-c530ec214f89',
      );

      fixture.componentRef.setInput('availableSections', [
        {
          id: '7aa28d82-c436-48e1-8181-c530ec214f89',
          courseCohortId: '11111111-1111-4111-8111-111111111111',
          title: 'Introducción',
          orderIndex: 0,
          isVisible: true,
          isActive: true,
          activeActivityCount: 2,
        },
      ]);
      fixture.componentRef.setInput('sectionsLoading', false);
      TestBed.tick();

      expect(selectDomValue('Sección que debe completar primero')).toBe(
        '7aa28d82-c436-48e1-8181-c530ec214f89',
      );
    });
  });

  it('says both field errors in one polite region, not one alert per field', () => {
    fixture.componentRef.setInput('groupsError', 'Elegí al menos un grupo.');
    fixture.componentRef.setInput('sectionsError', 'Elegí al menos una unidad.');
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('[role="alert"]')).toBeNull();
    const summary = host.querySelector('p.visually-hidden[role="status"]');
    expect(summary?.textContent).toContain('Elegí al menos un grupo.');
    expect(summary?.textContent).toContain('Elegí al menos una unidad.');
  });
});
