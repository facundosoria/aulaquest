import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { NEVER, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { GenericModal } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../../core/services/toast.service';

import { LlmGradingPrompt } from '../../data-access/llm-grading-prompt.models';
import {
  LlmGradingRubricService,
  LlmRubricWriteError,
} from '../../data-access/llm-grading-rubric.service';
import { LlmPromptApprovalModalComponent } from './llm-prompt-approval-modal.component';

describe('LlmPromptApprovalModalComponent', () => {
  const fingerprint = 'abcdef0123456789'.repeat(4);

  const input = {
    criteria: [
      {
        criterion_id: 'functional_correctness',
        label: 'Functional correctness',
        description: 'Satisfy the stated requirements.',
        weight: 70,
      },
      {
        criterion_id: 'code_quality',
        label: 'Code quality',
        description: 'Clear naming.',
        weight: 30,
      },
    ],
    private_instruction_sections: [
      { section_id: 'course_guidance', title: 'Course guidance', content: 'Be kind.' },
    ],
    submission: {
      language: '{{attempt.language}}',
      files: [{ path: '{{attempt.file_path}}', content: '{{attempt.file_content}}' }],
    },
    execution_evidence: { tests_total: '{{sandbox.tests_total}}' },
  };

  const pending: LlmGradingPrompt = {
    rubricVersionId: 'version-1',
    promptTemplateVersion: 'practical-grading-v2',
    previewSha256: fingerprint,
    systemInstructions: 'You evaluate repository programming solutions.',
    inputJson: JSON.stringify(input),
    outputSchemaJson: JSON.stringify({ required: ['criteria', 'summary', 'comments'] }),
    approvalStatus: 'PENDING',
    approvedBy: null,
    approvedAt: null,
  };
  const approvedPrompt: LlmGradingPrompt = {
    ...pending,
    approvalStatus: 'APPROVED',
    approvedBy: 'teacher-1',
    approvedAt: '2026-10-24T10:00:00Z',
  };

  const toast = { success: vi.fn(), warning: vi.fn(), error: vi.fn() };
  let service: { readPrompt: ReturnType<typeof vi.fn>; approvePrompt: ReturnType<typeof vi.fn> };
  let fixture: ComponentFixture<LlmPromptApprovalModalComponent>;

  const component = (): LlmPromptApprovalModalComponent => fixture.componentInstance;
  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  const open = (): void => {
    fixture = TestBed.createComponent(LlmPromptApprovalModalComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
  };

  const rejection = (status: number): LlmRubricWriteError =>
    new LlmRubricWriteError(status, 'rejected', {
      type: undefined,
      title: undefined,
      detail: undefined,
      retryAfter: undefined,
    });

  beforeEach(() => {
    toast.success.mockClear();
    service = {
      readPrompt: vi.fn(() => of(pending)),
      approvePrompt: vi.fn(() => of(approvedPrompt)),
    };
    TestBed.configureTestingModule({
      providers: [
        { provide: LlmGradingRubricService, useValue: service },
        { provide: ToastService, useValue: toast },
        provideSpanishI18n(),
      ],
    });
  });

  it('reads nothing until it is opened', () => {
    fixture = TestBed.createComponent(LlmPromptApprovalModalComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();

    expect(service.readPrompt).not.toHaveBeenCalled();
    expect(component().state()).toBe('idle');
  });

  it('reads the preview of the challenge every time it opens', () => {
    open();

    expect(service.readPrompt).toHaveBeenCalledWith('challenge-1');
    expect(component().state()).toBe('ready');
    expect(component().prompt()).toEqual(pending);
  });

  it('shows the prompt as one readable document, in the order the model reads it', () => {
    open();

    const shown = text();
    expect(shown).toContain('Revisá y aprobá el prompt de corrección');
    expect(shown).toContain('Plantilla: practical-grading-v2');
    expect(shown).toContain('Huella: abcdef012345…');
    expect(component().fingerprint()).toBe('abcdef012345');

    const order = [
      'Reglas de la plataforma',
      'You evaluate repository programming solutions.',
      'Qué tiene que evaluar',
      'Functional correctness',
      'Peso 70 %',
      'Satisfy the stated requirements.',
      'Tus instrucciones privadas',
      'Course guidance',
      'Be kind.',
      'Datos de cada corrección',
    ].map(piece => shown.indexOf(piece));
    expect(order.every(position => position >= 0)).toBe(true);
    expect(order).toEqual([...order].sort((a, b) => a - b));
  });

  it('names the data of each grading in plain words, never as {{…}} tokens', () => {
    open();

    const shown = text();
    expect(shown).toContain('Lenguaje del alumno');
    expect(shown).toContain('Nombre de cada archivo');
    expect(shown).toContain('Código de cada archivo');
    expect(shown).not.toContain('attempt.file_content');
    expect(shown).not.toContain('{{');
  });

  it('no longer explains the response format of the model', () => {
    open();

    expect(text()).not.toContain('Cómo tiene que responder la IA');
    expect(text()).not.toContain('Comentarios sobre líneas concretas');
    expect(text()).not.toContain('Texto completo tal como se envía');
  });

  it('leaves out what the prompt does not have', () => {
    service.readPrompt.mockReturnValue(
      of({
        ...pending,
        inputJson: JSON.stringify({
          criteria: input.criteria,
          private_instruction_sections: [],
        }),
      }),
    );

    open();

    expect(text()).not.toContain('Tus instrucciones privadas');
    expect(text()).not.toContain('Datos de cada corrección');
  });

  it('names the markers it knows and keeps the ones it does not know as they are', () => {
    service.readPrompt.mockReturnValue(
      of({
        ...pending,
        inputJson: JSON.stringify({
          criteria: input.criteria,
          submission: { extra: '{{something.unknown}}' },
        }),
      }),
    );

    open();

    expect(component().placeholderLabel('refactoring.tests_sha')).toBe('Medida de refactorización');
    expect(component().placeholderLabel('something.unknown')).toBe('');
    expect(text()).toContain('something.unknown');
  });

  it('shows the whole text instead of hiding it when it cannot be organized', () => {
    service.readPrompt.mockReturnValue(of({ ...pending, inputJson: 'not json' }));

    open();

    expect(component().inputView()).toBeNull();
    expect(text()).toContain('not json');
  });

  it('writes the whole prompt as one Markdown text, not as separate cards', () => {
    open();

    const markdown = component().promptMarkdown();
    expect(markdown).toContain('# Reglas de la plataforma\n\nYou evaluate repository programming');
    expect(markdown).toContain(
      '# Qué tiene que evaluar\n\n1. **Functional correctness** (Peso 70 %): Satisfy the stated requirements.\n2. **Code quality** (Peso 30 %): Clear naming.',
    );
    expect(markdown).toContain('# Tus instrucciones privadas\n\n## Course guidance\n\nBe kind.');
    expect(markdown).toContain('# Datos de cada corrección');
    expect(markdown).toContain('- Lenguaje del alumno');
    expect(markdown).not.toContain('{{');

    const block = (fixture.nativeElement as HTMLElement).querySelector('.prompt-text');
    expect(block?.textContent).toBe(markdown);
    expect(block?.getAttribute('role')).toBe('region');
    expect(block?.getAttribute('tabindex')).toBe('0');
    expect(
      (fixture.nativeElement as HTMLElement).querySelector(
        '.part, .items, .tags, generic-disclosure',
      ),
    ).toBeNull();
  });

  describe('approving', () => {
    it('cannot approve before the teacher says they read it', () => {
      open();

      expect(component().canApprove()).toBe(false);
      component().approve();

      expect(service.approvePrompt).not.toHaveBeenCalled();
    });

    it('sends the version and the fingerprint exactly as they were read', () => {
      const approved = vi.fn();
      open();
      component().approved.subscribe(approved);
      component().reviewed.set(true);

      component().approve();

      expect(service.approvePrompt).toHaveBeenCalledWith('challenge-1', {
        rubricVersionId: 'version-1',
        previewSha256: fingerprint,
      });
      expect(approved).toHaveBeenCalledWith(approvedPrompt);
      expect(component().open()).toBe(false);
      expect(toast.success).toHaveBeenCalledWith(
        'Prompt aprobado. El evaluador LLM ya puede usarse en este desafío.',
      );
    });

    it('does not report a dismissal after it approved', () => {
      const dismissed = vi.fn();
      open();
      component().dismissed.subscribe(dismissed);
      component().reviewed.set(true);
      component().approve();

      component().dismiss();

      expect(dismissed).not.toHaveBeenCalled();
    });

    it('locks the actions while the approval is in flight', () => {
      service.approvePrompt.mockReturnValue(NEVER);
      open();
      component().reviewed.set(true);

      component().approve();

      expect(component().approving()).toBe(true);
      expect(component().canApprove()).toBe(false);
      component().dismiss();
      expect(component().open()).toBe(true);
      // Escape and the X do not close it either while the approval is being stored.
      fixture.detectChanges();
      const modal = fixture.debugElement.query(By.directive(GenericModal))
        .componentInstance as GenericModal;
      expect(modal.dismissable()).toBe(false);
    });

    it('reads the preview again, and asks to review it, when the rubric changed meanwhile', () => {
      service.approvePrompt.mockReturnValue(throwError(() => rejection(409)));
      open();
      service.readPrompt.mockReturnValue(
        of({ ...pending, rubricVersionId: 'version-2', previewSha256: 'b'.repeat(64) }),
      );
      component().reviewed.set(true);

      component().approve();
      fixture.detectChanges();

      expect(service.readPrompt).toHaveBeenCalledTimes(2);
      expect(component().prompt()?.rubricVersionId).toBe('version-2');
      expect(component().stale()).toBe(true);
      expect(component().reviewed()).toBe(false);
      expect(service.approvePrompt).toHaveBeenCalledTimes(1);
      expect(text()).toContain('La rúbrica cambió mientras revisabas');
    });

    it('says the teacher is not the creator when the backend forbids it', () => {
      service.approvePrompt.mockReturnValue(throwError(() => rejection(403)));
      open();
      component().reviewed.set(true);

      component().approve();
      fixture.detectChanges();

      expect(component().approveError()).toBe(
        'Solo quien creó el desafío puede aprobar su prompt.',
      );
      expect(component().open()).toBe(true);
      expect(component().approving()).toBe(false);
    });

    it('keeps the pop-up open to try again after any other failure', () => {
      service.approvePrompt.mockReturnValue(throwError(() => rejection(500)));
      open();
      component().reviewed.set(true);

      component().approve();
      fixture.detectChanges();

      expect(component().approveError()).toBe('No se pudo aprobar el prompt. Probá de nuevo.');
      expect(text()).toContain('No se pudo aprobar el prompt. Probá de nuevo.');
      expect(component().canApprove()).toBe(true);
    });
  });

  it('closes at once, and reports it approved, when the prompt already was', () => {
    service.readPrompt.mockReturnValue(of(approvedPrompt));
    const approved = vi.fn();
    fixture = TestBed.createComponent(LlmPromptApprovalModalComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    component().approved.subscribe(approved);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();

    expect(approved).toHaveBeenCalledWith(approvedPrompt);
    expect(component().open()).toBe(false);
    expect(service.approvePrompt).not.toHaveBeenCalled();
  });

  it('says there is nothing to approve before the first save', () => {
    service.readPrompt.mockReturnValue(of(null));

    open();

    expect(component().state()).toBe('empty');
    expect(text()).toContain('Todavía no hay una rúbrica guardada');
    expect(component().canApprove()).toBe(false);
  });

  it('offers to try again when the preview cannot be read', () => {
    service.readPrompt.mockReturnValueOnce(throwError(() => rejection(500)));
    open();
    fixture.detectChanges();

    expect(component().state()).toBe('failed');
    expect(text()).toContain('No pudimos cargar el prompt');

    component().load();

    expect(component().state()).toBe('ready');
  });

  it('reports a dismissal once and writes nothing', () => {
    const dismissed = vi.fn();
    open();
    component().dismissed.subscribe(dismissed);

    component().dismiss();
    component().dismiss();

    expect(dismissed).toHaveBeenCalledTimes(1);
    expect(component().open()).toBe(false);
    expect(service.approvePrompt).not.toHaveBeenCalled();
  });

  it('starts over, without a stale notice, every time it opens again', () => {
    open();
    component().stale.set(true);
    component().reviewed.set(true);
    component().dismiss();

    component().open.set(true);
    fixture.detectChanges();

    expect(component().stale()).toBe(false);
    expect(component().reviewed()).toBe(false);
    expect(service.readPrompt).toHaveBeenCalledTimes(2);
  });
});
