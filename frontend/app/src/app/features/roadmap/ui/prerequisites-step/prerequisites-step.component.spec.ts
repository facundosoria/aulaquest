import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { Activity, Section } from '../../data-access/roadmap/roadmap.models';
import {
  emptyRequirementDraft,
  requirementCanvasOf,
  type RequirementDraft,
} from '../../domain/requirement-picker';
import { PrerequisitesStepComponent } from './prerequisites-step.component';

function node(id: string, name: string, isMandatory = true): Activity {
  return { id, name, type: 'theory', isMandatory, positionX: 0, positionY: 0 };
}

const COURSE: Section[] = [
  {
    id: 'u1',
    name: 'Unidad 1',
    xpThreshold: 0,
    order: 1,
    activities: [node('a', 'Intro'), node('b', 'Extra', false), node('owner', 'Nuevo')],
  },
  { id: 'u2', name: 'Unidad 2', xpThreshold: 0, order: 2, activities: [node('c', 'Cierre')] },
];

describe('PrerequisitesStepComponent', () => {
  async function create(): Promise<ComponentFixture<PrerequisitesStepComponent>> {
    await TestBed.configureTestingModule({
      imports: [PrerequisitesStepComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    const fixture = TestBed.createComponent(PrerequisitesStepComponent);
    fixture.componentRef.setInput('canvas', requirementCanvasOf(COURSE, 'node', 'owner'));
    fixture.componentRef.setInput('draft', emptyRequirementDraft());
    fixture.detectChanges();
    return fixture;
  }

  function host(fixture: ComponentFixture<PrerequisitesStepComponent>): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  it('marks refused candidates in words and as aria-disabled, never by colour alone', async () => {
    const fixture = await create();
    const refused = Array.from(host(fixture).querySelectorAll('button.pick')).find(button =>
      button.textContent?.includes('Extra'),
    );

    expect(refused?.getAttribute('aria-disabled')).toBe('true');
    expect(refused?.textContent).toContain('es opcional');
  });

  it('applies the batch into a new subgroup, makes it active and announces it', async () => {
    const fixture = await create();
    let draft: RequirementDraft | undefined;
    fixture.componentInstance.draft.subscribe(value => (draft = value));
    const step = fixture.componentInstance;

    step.onToggled({ id: 'a', name: 'Intro', selected: true });
    step.onToggled({ id: 'c', name: 'Cierre', selected: true });
    step.applyBatch('and');
    fixture.detectChanges();

    expect(draft?.operands).toEqual([
      {
        kind: 'group',
        id: 1,
        op: 'AND',
        minXpText: '',
        operands: [
          { kind: 'leaf', itemId: 'a' },
          { kind: 'leaf', itemId: 'c' },
        ],
      },
    ]);
    expect(host(fixture).querySelector('p.tpi-sr-only')?.textContent).toContain(
      '2 elementos agregados a «Subgrupo 1».',
    );
    expect(step.batch()).toEqual([]);

    step.setActiveGroup(1);
    fixture.detectChanges();
    const active = host(fixture).querySelector('[data-group="1"] button[aria-pressed="true"]');
    expect(active?.textContent).toContain('Grupo activo');
  });

  it('shows an invalid minimum XP as a field error and keeps the summary in words', async () => {
    const fixture = await create();
    fixture.componentInstance.setXp(0, '1.5');
    fixture.detectChanges();

    expect(host(fixture).textContent).toContain(
      'Escribí un número entero de 0 o más, sin signo ni decimales.',
    );
    expect(host(fixture).textContent).toContain('Sin prerrequisitos: se abre al entrar.');
  });
});
