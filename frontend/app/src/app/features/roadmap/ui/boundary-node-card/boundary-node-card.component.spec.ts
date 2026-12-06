import { type ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import type { Activity, BoundaryText } from '../../data-access/roadmap/roadmap.models';
import { BoundaryNodeCardComponent } from './boundary-node-card.component';

function boundaryNode(overrides: Partial<Activity> = {}): Activity {
  return {
    id: 'start-1',
    name: 'Bienvenidos',
    boundary: 'start',
    isMandatory: false,
    positionX: 0,
    positionY: 0,
    ...overrides,
  };
}

describe('BoundaryNodeCardComponent (HU-64)', () => {
  let fixture: ComponentFixture<BoundaryNodeCardComponent>;
  let saved: BoundaryText[];

  function render(node: Activity, canWrite = true): HTMLElement {
    fixture.componentRef.setInput('boundary', node.boundary ?? 'start');
    fixture.componentRef.setInput('node', node);
    fixture.componentRef.setInput('canWrite', canWrite);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function editButton(host: HTMLElement): HTMLButtonElement | null {
    return host.querySelector('.boundary-edit button');
  }

  function removeButton(host: HTMLElement): HTMLButtonElement | null {
    return host.querySelector('.boundary-remove button');
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [BoundaryNodeCardComponent],
      providers: [provideFakeI18n()],
    });
    fixture = TestBed.createComponent(BoundaryNodeCardComponent);
    saved = [];
    fixture.componentInstance.save.subscribe(text => saved.push(text));
  });

  it('shows the guide to add nodes while the teacher wrote no text', () => {
    const host = render(boundaryNode());

    expect(host.textContent).toContain('Bienvenidos');
    expect(host.querySelector('.boundary-guide')?.textContent).toContain(
      'roadmapNodes.boundary.startGuide',
    );
  });

  it("shows the teacher's own text instead of the guide, and the end guide for an end", () => {
    let host = render(boundaryNode({ description: 'Hola, curso' }));
    expect(host.querySelector('.boundary-text')?.textContent).toContain('Hola, curso');
    expect(host.querySelector('.boundary-guide')).toBeNull();

    host = render(boundaryNode({ id: 'end-1', name: 'Felicitaciones', boundary: 'end' }));
    expect(host.querySelector('.boundary-guide')?.textContent).toContain(
      'roadmapNodes.boundary.endGuide',
    );
  });

  it('offers no edit to whoever cannot write the roadmap', () => {
    expect(editButton(render(boundaryNode(), false))).toBeNull();
  });

  it('saves the trimmed name and text, and refuses a name that is too short', () => {
    const host = render(boundaryNode({ description: 'Viejo' }));
    editButton(host)!.click();
    fixture.detectChanges();

    const form = host.querySelector('form')!;
    const [name] = Array.from(host.querySelectorAll('input'));
    const text = host.querySelector('textarea')!;

    name.value = 'A';
    name.dispatchEvent(new Event('input'));
    form.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    expect(saved).toEqual([]);

    name.value = '  Arranque  ';
    name.dispatchEvent(new Event('input'));
    text.value = '  Empezamos acá  ';
    text.dispatchEvent(new Event('input'));
    form.dispatchEvent(new Event('submit'));

    expect(saved).toEqual([{ name: 'Arranque', description: 'Empezamos acá' }]);
  });

  it('takes the focus to the name when the form opens and back to «Editar» on cancel', async () => {
    const host = render(boundaryNode());
    editButton(host)!.click();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(document.activeElement).toBe(host.querySelector('input'));

    const cancel = Array.from(host.querySelectorAll('button')).find(button =>
      button.textContent?.includes('roadmapNodes.boundary.cancel'),
    );
    cancel!.click();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(host.querySelector('form')).toBeNull();
    expect(document.activeElement).toBe(editButton(host));
  });

  it('gives the focus back to «Editar» once the parent closes the saved form', async () => {
    const host = render(boundaryNode());
    editButton(host)!.click();
    fixture.detectChanges();

    fixture.componentInstance.close();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(document.activeElement).toBe(editButton(host));
  });

  it('asks before deleting and only then tells the parent', () => {
    let removed = 0;
    fixture.componentInstance.remove.subscribe(() => removed++);
    const host = render(boundaryNode());

    removeButton(host)!.click();
    fixture.detectChanges();
    expect(document.querySelector('generic-confirm-modal')).not.toBeNull();
    expect(removed).toBe(0);

    const modal = document.querySelector('generic-confirm-modal')!;
    const confirm = Array.from(modal.querySelectorAll('button')).find(button =>
      button.textContent?.includes('roadmapNodes.boundary.removeConfirm'),
    );
    confirm!.click();
    fixture.detectChanges();

    expect(removed).toBe(1);
  });

  it('offers no delete to whoever cannot write the roadmap', () => {
    expect(removeButton(render(boundaryNode(), false))).toBeNull();
  });
});
