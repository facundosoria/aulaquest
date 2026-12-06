import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { GradingKeyView } from '../../data-access/grading-key';
import { GradingKeyChipComponent } from './grading-key-chip.component';

describe('GradingKeyChipComponent', () => {
  let fixture: ComponentFixture<GradingKeyChipComponent>;

  function render(key: GradingKeyView | null, editable = true): HTMLElement {
    TestBed.configureTestingModule({
      imports: [GradingKeyChipComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(GradingKeyChipComponent);
    fixture.componentRef.setInput('key', key);
    fixture.componentRef.setInput('editable', editable);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows which key will grade the AI criteria', () => {
    const personal = render({ kind: 'personal', model: 'qwen3.8-max', issue: null });
    expect(personal.textContent).toContain('Corrige: tu key (qwen3.8-max)');
    expect(personal.querySelector('generic-button button')?.textContent).toContain('Cambiar');
  });

  it('offers to use the own key while the organization one grades', () => {
    const host = render({ kind: 'organization', model: null, issue: null });
    expect(host.textContent).toContain('Corrige: la key de la organización');
    expect(host.querySelector('generic-button button')?.textContent).toContain('Usar mi key');
  });

  it('says why the organization key grades when the own key fails', () => {
    const host = render({ kind: 'organization', model: null, issue: 'suspended' });
    expect(host.querySelector('.issue')?.textContent).toContain('suspendida');
  });

  it('hides the action for a read-only professor', () => {
    const host = render({ kind: 'organization', model: null, issue: null }, false);
    expect(host.querySelector('generic-button button')).toBeNull();
    expect(host.textContent).toContain('Corrige: la key de la organización');
  });

  it('emits manage when the button is pressed', () => {
    const host = render({ kind: 'organization', model: null, issue: null });
    let asked = 0;
    fixture.componentInstance.manage.subscribe(() => asked++);
    host.querySelector<HTMLButtonElement>('generic-button button')?.click();
    expect(asked).toBe(1);
  });
});
