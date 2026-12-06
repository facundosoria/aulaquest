import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { ModerationDecision } from '../../data-access/community.view';
import { ModerationDecisionModalComponent } from './moderation-decision-modal.component';

describe('ModerationDecisionModalComponent', () => {
  let fixture: ComponentFixture<ModerationDecisionModalComponent>;
  let host: HTMLElement;
  let confirmed: string[];

  const open = (decision: ModerationDecision): void => {
    fixture.componentRef.setInput('decision', decision);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ModerationDecisionModalComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(ModerationDecisionModalComponent);
    fixture.componentRef.setInput('decision', 'hide');
    fixture.detectChanges();
    host = fixture.nativeElement as HTMLElement;

    confirmed = [];
    fixture.componentInstance.confirmed.subscribe(reason => confirmed.push(reason));
  });

  function reason(): HTMLTextAreaElement {
    const field = host.querySelector<HTMLTextAreaElement>('generic-textarea textarea');
    if (!field) throw new Error('Reason textarea not rendered');
    return field;
  }

  function type(text: string): void {
    const field = reason();
    field.value = text;
    field.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  function button(text: string): HTMLButtonElement {
    const found = Array.from(host.querySelectorAll('button')).find(
      candidate => candidate.textContent?.trim() === text,
    );
    if (!found) throw new Error(`Button "${text}" not rendered`);
    return found;
  }

  function reasonError(): string {
    return (host.querySelector('generic-textarea .tpi-err')?.textContent ?? '').trim();
  }

  it('asks the moderator for a reason before running a decision', () => {
    open('hide');

    button('Ocultar contenido').click();
    fixture.detectChanges();

    expect(reasonError()).toContain('La razón es obligatoria');
    expect(confirmed).toEqual([]);
  });

  it('restores without a reason: the field says it is optional and the host gets it empty', () => {
    open('restore');

    expect(host.querySelector('generic-textarea')?.textContent).toContain('Opcional');
    button('Restaurar contenido').click();
    fixture.detectChanges();

    expect(reasonError()).toBe('');
    expect(confirmed).toEqual(['']);
  });

  it('still asks for a reason to reject a report', () => {
    open('dismiss');
    button('Rechazar reporte').click();
    fixture.detectChanges();

    expect(reasonError()).toContain('La razón es obligatoria');
    expect(confirmed).toEqual([]);
  });

  it('hands the trimmed reason to the host', () => {
    open('dismiss');
    type('   no incumple las normas   ');

    button('Rechazar reporte').click();
    fixture.detectChanges();

    expect(confirmed).toEqual(['no incumple las normas']);
  });

  it('labels the decision with its own title and confirm action', () => {
    open('restore');

    expect(host.textContent).toContain('Restaurar contenido');
  });

  it('explains what each decision does and that it reaches every pending report of the content', () => {
    open('restore');
    expect(host.textContent).toContain('El contenido vuelve a ser visible');

    open('hide');
    expect(host.textContent).toContain('todos los reportes pendientes sobre él se resuelven');

    open('dismiss');
    expect(host.textContent).toContain('se rechazan todos los reportes pendientes');
  });

  it('quotes the content at stake so the moderator confirms what it is', () => {
    fixture.componentRef.setInput('quoted', 'texto reportado');
    open('hide');

    expect(host.querySelector('.decision-quote')?.textContent).toContain('texto reportado');
  });

  it('names the author and the reporter in the subtitle, with only the parts it knows', () => {
    fixture.componentRef.setInput('author', 'Ana');
    fixture.componentRef.setInput('reporter', 'Beto');
    open('hide');
    expect(host.textContent).toContain('De Ana · reportado por Beto');

    fixture.componentRef.setInput('reporter', null);
    fixture.detectChanges();
    expect(host.textContent).toContain('De Ana');
  });

  it('shows the failure the backend answered as a danger callout', () => {
    fixture.componentRef.setInput('errorKey', 'community.errors.hide.conflict');
    open('hide');

    expect(host.querySelector('generic-callout[tone="danger"]')?.textContent).toContain(
      'Otro moderador ya resolvió este reporte',
    );
  });

  it('starts over when the dialog closes', () => {
    open('hide');
    type('algo');

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    fixture.detectChanges();

    fixture.componentInstance.open.set(true);
    fixture.detectChanges();

    expect(reason().value).toBe('');
  });

  describe('opens empty again, whatever way the previous one was closed', () => {
    function counter(): string {
      return (host.querySelector('generic-textarea')?.textContent ?? '').replace(/\s+/g, '');
    }

    function reopen(): void {
      fixture.componentInstance.open.set(true);
      fixture.detectChanges();
    }

    function expectEmpty(): void {
      expect(reason().value).toBe('');
      expect(counter()).toContain('0/500');
      expect(reasonError()).toBe('');
    }

    it('after the Cancelar button', () => {
      open('dismiss');
      type('QA test: reject post report');
      button('Cancelar').click();
      fixture.detectChanges();
      reopen();

      expectEmpty();
    });

    it('after the X button', () => {
      open('dismiss');
      type('QA test: reject post report');
      host.querySelector<HTMLButtonElement>('.tpi-modal-head button')?.click();
      fixture.detectChanges();
      reopen();

      expectEmpty();
    });

    it('after the host closes it once the decision was confirmed', () => {
      open('dismiss');
      type('QA test: reject post report');
      button('Rechazar reporte').click();
      fixture.detectChanges();
      expect(confirmed).toEqual(['QA test: reject post report']);

      fixture.componentInstance.open.set(false);
      fixture.detectChanges();
      reopen();

      expectEmpty();
    });

    it('clears the required-reason error a failed attempt left behind', () => {
      open('hide');
      button('Ocultar contenido').click();
      fixture.detectChanges();
      expect(reasonError()).toContain('La razón es obligatoria');

      button('Cancelar').click();
      fixture.detectChanges();
      reopen();

      expectEmpty();
    });

    it('does not clear the reason while the decision is being sent', () => {
      open('dismiss');
      type('en curso');
      fixture.componentRef.setInput('submitting', true);
      fixture.detectChanges();

      expect(reason().value).toBe('en curso');
    });
  });
});
