import { TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { AuthoringParameters } from '../types/challenge-response';
import { AuthoringParametersService } from './authoring-parameters.service';
import {
  FAKE_AUTHORING_PARAMETERS,
  FakeAuthoringParametersService,
  provideFakeAuthoringParameters,
} from './authoring-parameters.testing';
import { FieldHelpService, HelpField } from './field-help.service';

const BASIC_FIELDS: HelpField[] = ['type', 'retries', 'approvalThreshold', 'difficulty'];

const ADVANCED_FIELDS: HelpField[] = [
  'timeLimitMinutes',
  'onTimeLimit',
  'cooldownMinutes',
  'latePolicy',
  'latePenaltyPercent',
  'gradingMode',
  'maxScore',
  'thresholdInclusive',
  'scoreRounding',
  'countedAttempt',
  'retryPenaltyPercent',
  'qualityVariationEnabled',
  'aiAdjustmentEnabled',
  'itemsAllowed',
  'allowedItemEffects',
  'maxItemsPerAttempt',
  'resultsVisibility',
  'correctionRelease',
];

/** The AI block of the rules card: one help for the challenge and one for a single node. */
const AI_FIELDS: HelpField[] = ['llmAllowed'];

/** Options rewritten as a plain explanation instead of the "Qué hace / Cuándo / Ojo" outline. */
const REWRITTEN_FIELDS: HelpField[] = [
  'timeLimitMinutes',
  'onTimeLimit',
  'gradingMode',
  'scoreRounding',
  'itemsAllowed',
  'correctionRelease',
];

/** Fields of the create screen that were explained only there: they share the same help now. */
const CREATE_FIELDS: HelpField[] = [
  'modality',
  'language',
  'frontend',
  'description',
  'challengeCard',
  'rulesCard',
];

describe('FieldHelpService', () => {
  function setup(initial: AuthoringParameters | null = FAKE_AUTHORING_PARAMETERS): {
    help: FieldHelpService;
    parameters: FakeAuthoringParametersService;
  } {
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), provideFakeAuthoringParameters(initial)],
    });
    return {
      help: TestBed.inject(FieldHelpService),
      parameters: TestBed.inject(
        AuthoringParametersService,
      ) as unknown as FakeAuthoringParametersService,
    };
  }

  it('explains every field with no loose placeholder', () => {
    const { help } = setup(null);

    expect(
      [...BASIC_FIELDS, ...ADVANCED_FIELDS, ...AI_FIELDS].filter(field =>
        help.text(field).includes('{{'),
      ),
    ).toEqual([]);
  });

  it('keeps explaining when the engine leaves a figure table out', () => {
    const { help } = setup({
      ...FAKE_AUTHORING_PARAMETERS,
      xpByDifficulty: undefined,
    } as unknown as AuthoringParameters);

    expect(help.text('difficulty')).toContain('—');
  });

  it('explains the create screen fields with a name and a text of their own', () => {
    const { help } = setup(null);

    expect(CREATE_FIELDS.filter(field => !help.text(field).trim())).toEqual([]);
    expect(CREATE_FIELDS.filter(field => help.text(field).startsWith('challengeHelp.'))).toEqual(
      [],
    );
    expect(help.name('modality')).toBe('Modalidad');
    expect(help.label('rulesCard')).toContain('Reglas');
  });

  it('keeps the three-part outline only for the options that still use it', () => {
    const { help } = setup(null);

    const outlined = ADVANCED_FIELDS.filter(field => !REWRITTEN_FIELDS.includes(field));

    expect(outlined.filter(field => !help.text(field).includes('Qué hace:'))).toEqual([]);
    expect(outlined.filter(field => !help.text(field).includes('Cuándo:'))).toEqual([]);
    expect(outlined.filter(field => !help.text(field).includes('Ojo:'))).toEqual([]);
  });

  it('explains the basic fields in plain words, without parameter codes', () => {
    const { help } = setup();

    for (const field of BASIC_FIELDS) {
      expect(help.text(field)).not.toMatch(/PAR-\d+|Backoffice|Qué hace:/);
    }
    expect(help.steps('approvalThreshold')).toEqual([
      'Puntaje que el alumno tiene que superar para aprobar, de 0 a 100.',
      'Por ejemplo, con 60 aprueba desde 61: un 60 justo no alcanza.',
    ]);
  });

  it('says when to use each option that keeps the outline, not only what it is', () => {
    const { help } = setup(null);

    expect(
      ADVANCED_FIELDS.filter(
        field => !REWRITTEN_FIELDS.includes(field) && !help.text(field).includes('Cuándo:'),
      ),
    ).toEqual([]);
  });

  it('explains the type as theory versus practice, and that it cannot change later', () => {
    const { help } = setup();

    expect(help.steps('type')).toEqual([
      'El tipo define la modalidad de resolución: un desafío Teórico consta de preguntas y cuestionarios en la plataforma, mientras que uno Práctico requiere escribir y probar código de programación.',
      'Elegilo con atención: una vez guardado el borrador inicial, el tipo de desafío no puede modificarse.',
    ]);
  });

  it('explains the rewritten options in short steps, without the old labels', () => {
    const { help } = setup();

    const twoStepFields = REWRITTEN_FIELDS.filter(
      field => field !== 'onTimeLimit' && field !== 'correctionRelease',
    );

    expect(twoStepFields.filter(field => help.steps(field).length !== 2)).toEqual([]);
    expect(help.steps('onTimeLimit').length).toBe(3);
    // What it does, one step per mode, and what the student sees meanwhile.
    expect(help.steps('correctionRelease').length).toBe(5);
    expect(
      REWRITTEN_FIELDS.filter(field => /Qué hace:|Cuándo:|Ojo:/.test(help.text(field))),
    ).toEqual([]);
  });

  it('compares round up and round down with a concrete grade', () => {
    const { help } = setup();

    const example = help.steps('scoreRounding')[1];
    expect(example).toContain('el redondeo estándar sube a 71 y aprueba al superar el mínimo');
    expect(example).toContain(
      "'Hacia abajo' deja la nota en 70 y, con la regla por defecto, no alcanza para aprobar",
    );
  });

  it('tells the retries ceiling as its own last step', () => {
    const { help } = setup();

    expect(help.steps('retries').at(-1)).toBe(
      'Podés permitir hasta 4 intentos que no consumen vidas.',
    );
  });

  it('tells the experience of each difficulty as its own last step', () => {
    const { help } = setup();

    expect(help.steps('difficulty').at(-1)).toBe(
      'Hoy, al aprobar se ganan 100 puntos en Fácil, 250 en Medio y 500 en Difícil.',
    );
  });

  it('adds the PAR-04 and PAR-05 figures to the options they govern', () => {
    const { help } = setup();

    expect(help.text('qualityVariationEnabled')).toContain('PAR-04): variación de hasta 15 %');
    expect(help.text('aiAdjustmentEnabled')).toContain('PAR-05): bono o penalización de 20 %');
  });

  it('explains the whole AI block in one help: the Tutor, the tutor type, each type and the Evaluator', () => {
    const { help } = setup();

    expect(help.name('llmAllowed')).toBe('Uso de IA');
    expect(help.steps('llmAllowed').map(step => step.slice(0, step.indexOf(':')))).toEqual([
      'Tutor',
      'Tipo de tutor',
      'Tutor socrático',
      'Asistido',
      'Agéntico',
      'Evaluador',
    ]);
    // The XP by complexity (PAR-02) is not something this block decides.
    expect(help.text('llmAllowed')).not.toContain('PAR-02');
    expect(help.text('llmAllowed')).not.toContain('Sin IA');
  });

  it('leaves out the Backoffice line for options that have no Backoffice figure', () => {
    const { help } = setup();

    const fields = ['cooldownMinutes', 'latePolicy', 'llmAllowed', 'resultsVisibility'] as const;

    expect(fields.filter(field => help.text(field).includes('Hoy en Backoffice'))).toEqual([]);
  });

  it('keeps the static explanation when the engine does not expose the parameters', () => {
    const { help } = setup(null);

    expect(help.steps('retries')).toEqual([
      'Cuántos intentos puede hacer el alumno sin consumir una vida.',
      'Con 0, ningún intento sin consumir vidas.',
    ]);
    expect(help.text('difficulty')).not.toContain('Hoy,');
  });

  it('shows a dash for a figure the catalog does not carry instead of "undefined"', () => {
    const { help } = setup({ ...FAKE_AUTHORING_PARAMETERS, xpByDifficulty: { easy: 100 } });

    const text = help.text('difficulty');
    expect(text).toContain('100 puntos en Fácil, — en Medio y — en Difícil');
    expect(text).not.toContain('undefined');
  });

  it('follows the parameters when they arrive or change later', () => {
    const { help, parameters } = setup(null);
    expect(help.text('retries')).not.toContain('Podés permitir');

    parameters.value.set({ ...FAKE_AUTHORING_PARAMETERS, maxRetries: 9 });

    expect(help.text('retries')).toContain(
      'Podés permitir hasta 9 intentos que no consumen vidas.',
    );
  });

  it('names the help button after the field it explains', () => {
    const { help } = setup(null);

    expect(help.label('retries')).toBe('Ayuda sobre: Intentos que no consumen vidas');
    expect(help.label('type')).toBe('Ayuda sobre: Tipo de desafío');
    expect(help.label('approvalThreshold')).toBe('Ayuda sobre: Puntaje mínimo de aprobación');
    expect(help.label('timeLimitMinutes')).toBe('Ayuda sobre: Límite de tiempo (minutos)');
  });
});
