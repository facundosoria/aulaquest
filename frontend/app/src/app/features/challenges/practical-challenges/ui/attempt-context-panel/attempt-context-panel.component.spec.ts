import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { ChallengeType, ProgrammingLanguage } from '../../data-access/practical-challenges.models';
import { AttemptContextPanelComponent } from './attempt-context-panel.component';

describe('AttemptContextPanelComponent', () => {
  let fixture: ComponentFixture<AttemptContextPanelComponent>;

  const nativeText = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  const createPanel = (): void => {
    fixture.componentRef.setInput('statement', 'Implementá la función');
    fixture.componentRef.setInput('modality', ChallengeType.AlgorithmsWithAutomaticTests);
    fixture.componentRef.setInput('language', ProgrammingLanguage.Java);
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AttemptContextPanelComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(AttemptContextPanelComponent);
  });

  it('renders the statement, modality and language', () => {
    createPanel();

    const content = nativeText();
    expect(content).toContain('Implementá la función');
    expect(content).toContain('Código base + tests');
    expect(content).toContain('Java');
  });

  it('renders the statement as markdown through the viewer', () => {
    fixture.componentRef.setInput('statement', '# Arquitectura\n\n**Capas** del sistema');
    fixture.componentRef.setInput('modality', ChallengeType.ArchitectureAndMicroservicesModeling);
    fixture.componentRef.setInput('language', ProgrammingLanguage.Java);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('app-markdown-viewer h1')?.textContent).toBe('Arquitectura');
    expect(host.querySelector('app-markdown-viewer strong')?.textContent).toBe('Capas');
  });

  it('keeps the line breaks of a plain-text statement', () => {
    fixture.componentRef.setInput('statement', 'Primera línea\nSegunda línea');
    fixture.componentRef.setInput('modality', ChallengeType.AlgorithmsWithAutomaticTests);
    fixture.componentRef.setInput('language', ProgrammingLanguage.Java);
    fixture.detectChanges();

    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-markdown-viewer br'),
    ).not.toBeNull();
  });

  it('labels every modality of the domain, not only the hostable one', () => {
    fixture.componentRef.setInput('statement', 'Refactorizá el código');
    fixture.componentRef.setInput('modality', ChallengeType.Refactoring);
    fixture.componentRef.setInput('language', ProgrammingLanguage.Java);
    fixture.detectChanges();

    expect(nativeText()).toContain('Refactorización');
  });

  it('omits optional fields that are not provided', () => {
    createPanel();

    expect(nativeText()).not.toContain('Dificultad');
  });

  it('indicates when there are no enabled resources', () => {
    createPanel();

    expect(nativeText()).toContain('No hay recursos adicionales');
  });

  it('lists the workspace resources enabled for the student', () => {
    createPanel();
    fixture.componentRef.setInput('resources', ['template/src/Main.java', 'template/README.md']);
    fixture.detectChanges();

    const content = nativeText();
    expect(content).toContain('template/src/Main.java');
    expect(content).toContain('template/README.md');
    expect(content).not.toContain('No hay recursos adicionales');
  });

  describe('mandatory requirement', () => {
    const renderWith = (
      condition: { kind: 'BUG_FIXING' | 'REFACTORING'; ruleVersion?: number } | null,
    ): void => {
      fixture.componentRef.setInput('statement', 'Implementá la función');
      fixture.componentRef.setInput('modality', ChallengeType.BugFixing);
      fixture.componentRef.setInput('language', ProgrammingLanguage.Java);
      fixture.componentRef.setInput('mandatoryCondition', condition);
      fixture.detectChanges();
    };

    it('states the pinned no-regression requirement for an attempt pinned to version 1', () => {
      renderWith({ kind: 'BUG_FIXING', ruleVersion: 1 });

      expect(nativeText()).toContain(
        'Los tests que fallaban con el código original tienen que pasar.',
      );
      expect(nativeText()).toContain('Los tests que ya pasaban tienen que seguir pasando');
    });

    it('does not promise a check the attempt will not get when it follows the historical rule', () => {
      renderWith({ kind: 'BUG_FIXING' });

      expect(nativeText()).toContain(
        'Los tests que fallaban con el código original tienen que pasar.',
      );
      expect(nativeText()).not.toContain('Los tests que ya pasaban');
    });

    it('states the refactoring requirement', () => {
      renderWith({ kind: 'REFACTORING' });

      expect(nativeText()).toContain('Todos los tests de regresión tienen que ejecutarse y pasar');
    });

    it('shows no requirement when the attempt has none', () => {
      renderWith(null);

      expect(nativeText()).not.toContain('Qué tenés que cumplir para aprobar');
    });
  });
});
