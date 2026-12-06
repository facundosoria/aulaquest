import { ComponentFixture, TestBed } from '@angular/core/testing';

import { describe, expect, it } from 'vitest';

import { provideEnglishI18n, provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { PRACTICAL_AUTHORING_USER_INSTRUCTION_MAX_CHARS } from '../../data-access/practical-authoring.service';

import { AuthoringFileChange } from './practical-authoring-acceptance';
import {
  AuthoringCopilotPhase,
  AuthoringPanelProposal,
  PracticalAuthoringPanelComponent,
} from './practical-authoring-panel.component';

const CHANGES: readonly AuthoringFileChange[] = [
  {
    path: 'src/main/Main.java',
    operation: 'MODIFY',
    beforeSha256: 'a'.repeat(64),
    afterContent: 'class Main { int value; }',
  },
  {
    path: 'src/main/a_B.java',
    operation: 'CREATE',
    beforeSha256: null,
    afterContent: 'class Nueva {}',
  },
];

const PROPOSAL: AuthoringPanelProposal = {
  proposalId: 'proposal-1',
  operationId: 'operation-1',
  challengeId: 'challenge-1',
  status: 'PENDING_REVIEW',
  summary: 'Agrega una validación y un archivo nuevo.',
  operations: CHANGES,
};

describe('PracticalAuthoringPanelComponent', () => {
  let fixture: ComponentFixture<PracticalAuthoringPanelComponent>;

  function setup(
    phase: AuthoringCopilotPhase = 'idle',
    overrides: {
      enabled?: boolean;
      proposal?: AuthoringPanelProposal | null;
      selectedPaths?: readonly string[];
      english?: boolean;
    } = {},
  ): void {
    TestBed.configureTestingModule({
      imports: [PracticalAuthoringPanelComponent],
      providers: [overrides.english ? provideEnglishI18n() : provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(PracticalAuthoringPanelComponent);
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('enabled', overrides.enabled ?? true);
    fixture.componentRef.setInput('phase', phase);
    fixture.componentRef.setInput('proposal', overrides.proposal ?? null);
    fixture.componentRef.setInput(
      'selectedPaths',
      overrides.selectedPaths ??
        (overrides.proposal ?? null)?.operations.map(change => change.path) ??
        [],
    );
    fixture.detectChanges();
  }

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function phaseBadgeText(): string {
    return host().querySelector('.panel-header generic-badge')?.textContent?.trim() ?? '';
  }

  function control(testId: string): HTMLButtonElement {
    const element = host().querySelector<HTMLElement>(`[data-testid="${testId}"]`);
    const button = element?.querySelector<HTMLButtonElement>('button');
    if (!button) throw new Error(`No button for ${testId}`);
    return button;
  }

  function instructionField(): HTMLTextAreaElement {
    const field = host().querySelector<HTMLTextAreaElement>(
      '[data-testid="copilot-instruction"] textarea',
    );
    if (!field) throw new Error('No native instruction textarea');
    return field;
  }

  it('opens from the activator and shows why it is disabled', () => {
    setup('idle', { enabled: false });
    fixture.componentRef.setInput('open', false);
    fixture.componentRef.setInput('disabledReason', 'Falta una revisión guardada.');
    fixture.detectChanges();

    expect(control('copilot-activator').disabled).toBe(false);
    expect(host().querySelector('.disabled-reason')?.textContent).toContain(
      'Falta una revisión guardada.',
    );

    control('copilot-activator').click();
    fixture.detectChanges();

    expect(fixture.componentInstance.open()).toBe(true);
    expect(host().querySelector('[data-testid="copilot-panel"]')).not.toBeNull();
  });

  it('hides its activator when the page hosts the side-panel trigger', () => {
    setup('idle');
    fixture.componentRef.setInput('showActivator', false);
    fixture.detectChanges();

    expect(host().querySelector('[data-testid="copilot-activator"]')).toBeNull();
    expect(host().querySelector('[data-testid="copilot-panel"]')).not.toBeNull();
  });

  it('keeps the panel title at level 2 and the section headings at level 3', () => {
    setup('ready', { proposal: PROPOSAL });

    const levels = Array.from(host().querySelectorAll<HTMLElement>('[role="heading"]')).map(
      heading => heading.getAttribute('aria-level'),
    );
    expect(levels).toEqual(['2', '3', '3']);
  });

  it('shows the translated panel hint without the removed explorer helper', () => {
    setup('ready', { proposal: PROPOSAL });

    expect(host().textContent).toContain('Generá propuestas personalizadas para este desafío.');
    expect(host().textContent).not.toContain('Usá el nombre de cada archivo');
  });

  it('translates the panel hint in English', () => {
    setup('idle', { english: true });

    expect(host().textContent).toContain('Generate custom proposals for this challenge.');
  });

  it('shows the spinner while starting or active and hides it once the phase settles', () => {
    const spinner = (): HTMLElement | null =>
      host().querySelector<HTMLElement>('[data-testid="copilot-spinner"]');

    setup('starting');
    expect(spinner()).not.toBeNull();
    expect(spinner()?.querySelector('[role="status"]')?.getAttribute('aria-label')).toBe(
      'Generación en curso',
    );
    expect(host().textContent).toContain('Esperando a que el copiloto empiece a generar');

    fixture.componentRef.setInput('phase', 'active');
    fixture.detectChanges();
    expect(spinner()).not.toBeNull();
    expect(host().textContent).toContain('El copiloto está generando una propuesta');

    fixture.componentRef.setInput('phase', 'ready');
    fixture.componentRef.setInput('proposal', PROPOSAL);
    fixture.detectChanges();
    expect(spinner()).toBeNull();

    fixture.componentRef.setInput('phase', 'failed');
    fixture.detectChanges();
    expect(spinner()).toBeNull();
  });

  it('translates the spinner accessible label', () => {
    setup('active', { english: true });

    expect(
      host()
        .querySelector('[data-testid="copilot-spinner"] [role="status"]')
        ?.getAttribute('aria-label'),
    ).toBe('Generation in progress');
  });

  it('starts with the instruction the page already knows', () => {
    setup('idle');
    fixture.componentRef.setInput('initialInstruction', 'Generá el práctico de la sección');
    fixture.detectChanges();

    expect(instructionField().value).toBe('Generá el práctico de la sección');
  });

  it('requires an instruction and emits it trimmed', () => {
    setup('idle');
    const instructions: string[] = [];
    fixture.componentInstance.generate.subscribe(value => instructions.push(value));

    expect(control('copilot-generate').disabled).toBe(true);
    fixture.componentInstance.instruction.set('  agregá validación  ');
    fixture.detectChanges();
    expect(control('copilot-generate').disabled).toBe(false);

    control('copilot-generate').click();

    expect(instructions).toEqual(['agregá validación']);
  });

  it('blocks an instruction over the enriched limit without truncating the typed text', () => {
    setup('idle');
    const tooLong = 'x'.repeat(PRACTICAL_AUTHORING_USER_INSTRUCTION_MAX_CHARS + 1);
    fixture.componentInstance.instruction.set(tooLong);
    fixture.detectChanges();

    expect(instructionField().value).toBe(tooLong);
    expect(control('copilot-generate').disabled).toBe(true);
    expect(host().textContent).toContain(
      `hasta ${PRACTICAL_AUTHORING_USER_INSTRUCTION_MAX_CHARS} caracteres`,
    );
  });

  it('disables the native instruction and generate, and emits nothing, while disabled', () => {
    setup('idle', { enabled: false });
    const generated: string[] = [];
    fixture.componentInstance.generate.subscribe(value => generated.push(value));
    fixture.componentInstance.instruction.set('agregá validación');
    fixture.detectChanges();

    expect(instructionField().disabled).toBe(true);
    expect(control('copilot-generate').disabled).toBe(true);

    host()
      .querySelector('form')
      ?.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));

    expect(generated).toEqual([]);
  });

  it('re-enables the instruction when the copilot is enabled and not busy', () => {
    setup('idle', { enabled: true });
    expect(instructionField().disabled).toBe(false);
    expect(control('copilot-generate').disabled).toBe(true);

    fixture.componentInstance.instruction.set('agregá validación');
    fixture.detectChanges();
    expect(control('copilot-generate').disabled).toBe(false);

    fixture.componentRef.setInput('enabled', false);
    fixture.detectChanges();
    expect(instructionField().disabled).toBe(true);
    expect(control('copilot-generate').disabled).toBe(true);

    fixture.componentRef.setInput('enabled', true);
    fixture.componentRef.setInput('phase', 'starting');
    fixture.detectChanges();
    expect(host().querySelector('[data-testid="copilot-instruction"]')).toBeNull();
    expect(host().querySelector('[data-testid="copilot-generate"]')).toBeNull();

    fixture.componentRef.setInput('phase', 'idle');
    fixture.detectChanges();
    expect(instructionField().disabled).toBe(false);
  });

  it('shows the proposal summary and accepts the subset chosen in the panel', () => {
    setup('ready', {
      proposal: PROPOSAL,
      selectedPaths: ['src/main/Main.java'],
    });
    const accepted: (readonly string[])[] = [];
    fixture.componentInstance.accept.subscribe(paths => accepted.push(paths));

    expect(host().textContent).toContain('Agrega una validación y un archivo nuevo.');
    expect(host().querySelector('[data-testid="copilot-selection-count"]')?.textContent).toContain(
      '1 de 2 archivos incluidos',
    );
    expect(host().querySelector('[data-testid="copilot-changes"]')).toBeNull();

    control('copilot-accept').click();

    expect(accepted).toEqual([['src/main/Main.java']]);
  });

  it('shows basenames only and replaces known full paths in an existing summary', () => {
    setup('ready', {
      proposal: {
        ...PROPOSAL,
        summary: 'Actualiza src/main/Main.java y main/Main.java.',
        operations: [
          {
            path: 'src/main/Main.java',
            operation: 'MODIFY',
            beforeSha256: 'a'.repeat(64),
            afterContent: 'class Main {}',
          },
          {
            path: 'main/Main.java',
            operation: 'CREATE',
            beforeSha256: null,
            afterContent: 'class Main {}',
          },
        ],
      },
    });

    const text = host().textContent ?? '';
    expect(text).toContain('Actualiza Main.java y Main.java.');
    expect(text).not.toContain('src/main/Main.java');
    expect(text).not.toContain('main/Main.java');
    const names = Array.from(
      host().querySelectorAll<HTMLInputElement>('input[type="checkbox"]'),
    ).map(input =>
      input.closest('label')?.querySelector('.tpi-check-text > span')?.textContent?.trim(),
    );
    expect(names).toEqual(['Main.java', 'Main.java']);
  });

  it('changes selection from the checkbox and opens the diff from the filename', () => {
    const duplicateChanges: readonly AuthoringFileChange[] = [
      {
        path: 'src/main/Main.java',
        operation: 'MODIFY',
        beforeSha256: 'a'.repeat(64),
        afterContent: 'class Main { int main; }',
      },
      {
        path: 'src/test/Main.java',
        operation: 'CREATE',
        beforeSha256: null,
        afterContent: 'class MainTest {}',
      },
    ];
    setup('ready', {
      proposal: { ...PROPOSAL, operations: duplicateChanges },
      selectedPaths: duplicateChanges.map(change => change.path),
    });
    const included: { path: string; included: boolean }[] = [];
    const previewed: string[] = [];
    fixture.componentInstance.fileIncludedChange.subscribe(value => included.push(value));
    fixture.componentInstance.previewFile.subscribe(path => previewed.push(path));

    const rows = host().querySelectorAll<HTMLElement>('.proposal-file');
    expect(rows.length).toBe(2);
    expect(rows[0].textContent).toContain('Main.java');
    expect(rows[1].textContent).toContain('Main.java');
    expect(rows[1].querySelector('[role="group"]')?.getAttribute('aria-label')).toBe(
      'src/test/Main.java',
    );

    rows[1].querySelector<HTMLInputElement>('input[type="checkbox"]')!.click();
    expect(included).toEqual([{ path: 'src/test/Main.java', included: false }]);
    expect(previewed).toEqual([]);

    const preview = rows[1].querySelector<HTMLButtonElement>(
      '[data-testid="copilot-file-preview"] button',
    )!;
    expect(preview.textContent?.trim()).toBe('Main.java');
    expect(preview.getAttribute('aria-label')).toBe('Ver el cambio de src/test/Main.java');
    expect(preview.getAttribute('aria-label')).toContain(preview.textContent?.trim());
    preview.click();
    expect(included).toEqual([{ path: 'src/test/Main.java', included: false }]);
    expect(previewed).toEqual(['src/test/Main.java']);
  });

  it('blocks accepting an empty selection and explains it', () => {
    setup('ready', { proposal: PROPOSAL, selectedPaths: [] });
    let selects = 0;
    let clears = 0;
    fixture.componentInstance.selectAll.subscribe(() => (selects += 1));
    fixture.componentInstance.clearSelection.subscribe(() => (clears += 1));

    expect(control('copilot-accept').disabled).toBe(true);
    expect(host().querySelector('.selection-warning')?.textContent).toContain(
      'Seleccioná al menos un archivo',
    );
    control('copilot-clear-selection').click();
    expect(clears).toBe(1);
    expect(selects).toBe(0);
  });

  describe('rejecting the proposal', () => {
    const dialog = (): Element | null =>
      host().querySelector('generic-confirm-modal [role="alertdialog"]');

    it('asks first, and emits reject only on confirm without touching the proposal', () => {
      setup('ready', { proposal: PROPOSAL });
      let rejected = 0;
      fixture.componentInstance.reject.subscribe(() => (rejected += 1));

      control('copilot-reject').click();
      fixture.detectChanges();

      expect(rejected).toBe(0);
      expect(dialog()).not.toBeNull();
      expect(dialog()!.textContent).toContain('Rechazar propuesta');

      const buttons = Array.from(dialog()!.querySelectorAll<HTMLButtonElement>('button'));
      buttons[buttons.length - 1].click();
      fixture.detectChanges();

      expect(rejected).toBe(1);
      expect(dialog()).toBeNull();
      expect(fixture.componentInstance.proposal()).toBe(PROPOSAL);
    });

    it('emits nothing when a decision started meanwhile and the confirmation is accepted late', () => {
      setup('ready', { proposal: PROPOSAL });
      let rejected = 0;
      fixture.componentInstance.reject.subscribe(() => (rejected += 1));

      control('copilot-reject').click();
      fixture.detectChanges();
      expect(dialog()).not.toBeNull();

      // The accept (or another decision) went out while the question was open.
      fixture.componentRef.setInput('phase', 'deciding');
      fixture.detectChanges();
      const buttons = Array.from(dialog()!.querySelectorAll<HTMLButtonElement>('button'));
      buttons[buttons.length - 1].click();
      fixture.detectChanges();

      expect(rejected).toBe(0);
    });

    it('keeps the proposal and registers nothing when the rejection is cancelled', () => {
      setup('ready', { proposal: PROPOSAL });
      let rejected = 0;
      fixture.componentInstance.reject.subscribe(() => (rejected += 1));

      control('copilot-reject').click();
      fixture.detectChanges();
      dialog()!.querySelector<HTMLButtonElement>('button')!.click();
      fixture.detectChanges();

      expect(rejected).toBe(0);
      expect(dialog()).toBeNull();
      expect(fixture.componentInstance.proposal()).toBe(PROPOSAL);
    });
  });

  it('keeps the proposal visible and disables decisions while deciding', () => {
    setup('deciding', { proposal: PROPOSAL });

    expect(control('copilot-accept').disabled).toBe(true);
    expect(control('copilot-reject').disabled).toBe(true);
    expect(host().textContent).toContain('Aceptando…');
  });

  it('offers a retry when the reload recovery check failed', () => {
    setup('idle');
    let retries = 0;
    fixture.componentInstance.retryRecovery.subscribe(() => (retries += 1));
    fixture.componentRef.setInput('recoveryFailed', true);
    fixture.detectChanges();

    expect(host().textContent).toContain('Comprobación pendiente');
    expect(control('copilot-retry-recovery').textContent).toContain('Volver a comprobar');
    control('copilot-retry-recovery').click();

    expect(retries).toBe(1);
  });

  it('offers a manual status check after an uncertain decision', () => {
    setup('uncertain');
    let consulted = 0;
    fixture.componentInstance.consultStatus.subscribe(() => (consulted += 1));

    expect(host().textContent).toContain('Estado de la decisión');
    expect(host().textContent).not.toContain('No pudimos confirmar la decisión');
    expect(phaseBadgeText()).toBe('Sin aplicar');
    control('copilot-consult').click();

    expect(consulted).toBe(1);
    expect(host().querySelector('[data-testid="copilot-generate"]')).toBeNull();
  });

  it.each([
    {
      status: 'PENDING_REVIEW',
      statusText: 'La propuesta sigue pendiente de decisión.',
    },
    {
      status: 'ACCEPTED',
      statusText:
        'El servidor registró la aceptación, pero esta lectura muestra la propuesta original y no el subconjunto aceptado.',
    },
    {
      status: 'REJECTED',
      statusText: 'El servidor registró el rechazo. El borrador no cambió.',
    },
  ])('does not contradict a definitive consulted status ($status)', ({ status, statusText }) => {
    setup('uncertain', { proposal: { ...PROPOSAL, status } });
    fixture.componentRef.setInput('confirmed', false);
    fixture.componentRef.setInput('statusMessage', statusText);
    fixture.detectChanges();

    expect(host().textContent).toContain(statusText);
    expect(host().textContent).toContain('Estado de la decisión');
    expect(host().textContent).not.toContain('No pudimos confirmar la decisión');
    expect(phaseBadgeText()).toBe('Sin aplicar');
    expect(host().querySelector('[data-testid="copilot-accept"]')).toBeNull();
  });

  it('uses the neutral uncertain callout in English too', () => {
    setup('uncertain', { english: true });
    fixture.componentRef.setInput('statusMessage', 'The proposal is still pending a decision.');
    fixture.detectChanges();

    expect(host().textContent).toContain('Decision status');
    expect(host().textContent).toContain('The proposal is still pending a decision.');
    expect(host().textContent).not.toContain('We could not confirm the decision');
    expect(host().textContent).not.toContain('The acceptance was confirmed on the server');
    expect(phaseBadgeText()).toBe('Not applied');
  });

  it('keeps the confirmed English copy instead of the neutral uncertain title', () => {
    setup('uncertain', { english: true, proposal: PROPOSAL });
    fixture.componentRef.setInput('confirmed', true);
    fixture.detectChanges();

    expect(host().textContent).toContain('The acceptance was confirmed on the server');
    expect(host().textContent).toContain('Content confirmed by the server');
    expect(host().textContent).not.toContain('Decision status');
    expect(phaseBadgeText()).toBe('Not applied');
  });

  it('explains a confirmed acceptance that could not be applied, read-only', () => {
    setup('uncertain', { proposal: PROPOSAL });
    fixture.componentRef.setInput('confirmed', true);
    fixture.detectChanges();

    expect(host().textContent).toContain('La aceptación quedó confirmada en el servidor');
    expect(host().textContent).toContain('Contenido confirmado por el servidor');
    expect(phaseBadgeText()).toBe('Sin aplicar');
    expect(host().querySelector('[data-testid="copilot-accept"]')).toBeNull();
  });

  it('does not present an unconfirmed proposal as server-confirmed content', () => {
    setup('uncertain', { proposal: PROPOSAL });
    fixture.componentRef.setInput('confirmed', false);
    fixture.detectChanges();

    expect(host().textContent).not.toContain('Contenido confirmado por el servidor');
    expect(host().textContent).toContain('propuesta original');
    expect(host().querySelector('[data-testid="copilot-accept"]')).toBeNull();
  });

  it('keeps a consulted original change set read-only without claiming it is the accepted subset', () => {
    setup('uncertain', { proposal: { ...PROPOSAL, status: 'ACCEPTED' } });
    fixture.componentRef.setInput('confirmed', false);
    fixture.componentRef.setInput(
      'statusMessage',
      'El servidor registró la aceptación, pero esta lectura muestra la propuesta original y no el subconjunto aceptado. No se aplicó nada al borrador; no la apliques automáticamente.',
    );
    fixture.detectChanges();

    expect(host().textContent).not.toContain('Contenido confirmado por el servidor');
    expect(host().textContent).toContain('no el subconjunto aceptado');
    expect(host().querySelector('[data-testid="copilot-accept"]')).toBeNull();
  });

  it('shows the accepted outcome and offers another generation without saving', () => {
    setup('accepted', { enabled: true });
    fixture.componentRef.setInput(
      'statusMessage',
      'Propuesta aceptada. Los cambios quedaron en el borrador local.',
    );
    fixture.detectChanges();

    expect(host().textContent).toContain('Propuesta aceptada');
    expect(control('copilot-generate')).not.toBeNull();
    expect(host().querySelector('[data-testid="copilot-accept"]')).toBeNull();
  });

  it('renders a translated error without a stack trace', () => {
    setup('failed');
    fixture.componentRef.setInput('errorMessage', 'El archivo cambió desde la propuesta.');
    fixture.detectChanges();

    expect(host().textContent).toContain('No se pudo completar la operación');
    expect(host().textContent).toContain('El archivo cambió desde la propuesta.');
  });
});
