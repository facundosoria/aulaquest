import { describe, expect, it } from 'vitest';
import type { TutorView } from '../../../../shared/ipc';
import {
  deriveTutorViewModel,
  formatCountdown,
  type TutorViewModel,
} from './tutor-view-controller';

describe('formatCountdown', () => {
  it('formats seconds into mm:ss', () => {
    expect(formatCountdown(0)).toBe('0:00');
    expect(formatCountdown(5)).toBe('0:05');
    expect(formatCountdown(59)).toBe('0:59');
    expect(formatCountdown(60)).toBe('1:00');
    expect(formatCountdown(65)).toBe('1:05');
    expect(formatCountdown(3599)).toBe('59:59');
  });

  it('clamps negative numbers to 0:00', () => {
    expect(formatCountdown(-1)).toBe('0:00');
    expect(formatCountdown(-50)).toBe('0:00');
  });
});

describe('deriveTutorViewModel - counter and sendEnabled logic', () => {
  const baseIdleView: TutorView = {
    status: 'idle',
    messages: [],
    retryOnly: false,
  };

  it('calculates counter and flags correctly for empty or whitespace-only input', () => {
    const vmEmpty = deriveTutorViewModel(baseIdleView, '');
    expect(vmEmpty.counterText).toBe('0/2000');
    expect(vmEmpty.isOverLimit).toBe(false);
    expect(vmEmpty.sendEnabled).toBe(false);

    const vmSpaces = deriveTutorViewModel(baseIdleView, '   ');
    expect(vmSpaces.counterText).toBe('0/2000');
    expect(vmSpaces.isOverLimit).toBe(false);
    expect(vmSpaces.sendEnabled).toBe(false);
  });

  it('calculates counter using trimmed character length', () => {
    const vm = deriveTutorViewModel(baseIdleView, '  hola mundo  ');
    expect(vm.counterText).toBe('10/2000');
    expect(vm.isOverLimit).toBe(false);
    expect(vm.sendEnabled).toBe(true);
  });

  it('handles exact 2000 characters limit', () => {
    const text2000 = 'a'.repeat(2000);
    const vm = deriveTutorViewModel(baseIdleView, `  ${text2000}  `);
    expect(vm.counterText).toBe('2000/2000');
    expect(vm.isOverLimit).toBe(false);
    expect(vm.sendEnabled).toBe(true);
  });

  it('marks isOverLimit and disables send when trimmed length exceeds 2000', () => {
    const text2001 = 'a'.repeat(2001);
    const vm = deriveTutorViewModel(baseIdleView, text2001);
    expect(vm.counterText).toBe('2001/2000');
    expect(vm.isOverLimit).toBe(true);
    expect(vm.sendEnabled).toBe(false);
  });
});

describe('deriveTutorViewModel - panel states matrix (table-driven)', () => {
  interface TestCase {
    readonly description: string;
    readonly view: TutorView;
    readonly inputText?: string;
    readonly remainingSecondsSource?: number | (() => number);
    readonly expected: {
      readonly emptyState: boolean;
      readonly inputEnabled: boolean;
      readonly sendEnabled: boolean;
      readonly retryVisible: boolean;
      readonly statusBarKey: string;
      readonly notice?:
        | {
            readonly kind: 'warn' | 'info' | 'error';
            readonly i18nKey: string;
            readonly params?: Readonly<Record<string, string | number>>;
          }
        | undefined;
      readonly secondsRemaining?: number | undefined;
    };
  }

  const cases: TestCase[] = [
    {
      description: 'idle, sin mensajes -> emptyState true, input enabled, ready status',
      view: {
        status: 'idle',
        messages: [],
        retryOnly: false,
      },
      inputText: '',
      expected: {
        emptyState: true,
        inputEnabled: true,
        sendEnabled: false,
        retryVisible: false,
        statusBarKey: 'workbench.tutor.status.ready',
        notice: undefined,
      },
    },
    {
      description: 'idle, con mensajes (ej. tras reiniciar/recibir historial) -> emptyState false',
      view: {
        status: 'idle',
        messages: [{ role: 'user', content: 'hola' }],
        retryOnly: false,
      },
      inputText: 'pregunta',
      expected: {
        emptyState: false,
        inputEnabled: true,
        sendEnabled: true,
        retryVisible: false,
        statusBarKey: 'workbench.tutor.status.ready',
        notice: undefined,
      },
    },
    {
      description: 'completed -> conversacion visible, input habilitado, ready status',
      view: {
        status: 'completed',
        messages: [
          { role: 'user', content: '¿Qué caso borde falta?' },
          { role: 'assistant', content: 'Revisá qué pasa con listas vacías.' },
        ],
        retryOnly: false,
      },
      inputText: 'gracias',
      expected: {
        emptyState: false,
        inputEnabled: true,
        sendEnabled: true,
        retryVisible: false,
        statusBarKey: 'workbench.tutor.status.ready',
        notice: undefined,
      },
    },
    {
      description:
        'waiting -> input deshabilitado, send deshabilitado, waiting status, thinking visible',
      view: {
        status: 'waiting',
        messages: [{ role: 'user', content: 'ayuda' }],
        retryOnly: false,
      },
      inputText: 'otra cosa',
      expected: {
        emptyState: false,
        inputEnabled: false,
        sendEnabled: false,
        retryVisible: false,
        statusBarKey: 'workbench.tutor.status.waiting',
        notice: undefined,
      },
    },
    {
      description: 'blocked -> respuesta como aviso warn, input habilitado, paused status',
      view: {
        status: 'blocked',
        messages: [{ role: 'user', content: 'dame la solucion' }],
        retryOnly: false,
      },
      inputText: 'ahora pregunto bien',
      expected: {
        emptyState: false,
        inputEnabled: true,
        sendEnabled: true,
        retryVisible: false,
        statusBarKey: 'workbench.tutor.status.paused',
        notice: {
          kind: 'warn',
          i18nKey: 'workbench.tutor.blocked',
        },
      },
    },
    {
      description:
        'unavailable (respuesta del servidor) -> aviso info, input habilitado, unavailable status',
      view: {
        status: 'unavailable',
        messages: [],
        retryOnly: false,
      },
      inputText: 'texto',
      expected: {
        emptyState: true,
        inputEnabled: true,
        sendEnabled: true,
        retryVisible: false,
        statusBarKey: 'workbench.tutor.status.unavailable',
        notice: {
          kind: 'info',
          i18nKey: 'workbench.tutor.unavailable',
        },
      },
    },
    {
      description:
        'error + rate-limited con tiempo restante > 0 -> aviso warn con cuenta regresiva, input deshabilitado',
      view: {
        status: 'error',
        failure: {
          code: 'rate-limited',
          retryable: true,
          retryAfterSec: 45,
        },
        messages: [],
        retryOnly: false,
      },
      inputText: 'algo',
      remainingSecondsSource: 45,
      expected: {
        emptyState: true,
        inputEnabled: false,
        sendEnabled: false,
        retryVisible: false,
        statusBarKey: 'workbench.tutor.status.paused',
        notice: {
          kind: 'warn',
          i18nKey: 'workbench.tutor.rateLimited',
          params: { time: '0:45' },
        },
        secondsRemaining: 45,
      },
    },
    {
      description:
        'error + rate-limited cuando la cuenta regresiva llega a 0 -> input habilitado de nuevo',
      view: {
        status: 'error',
        failure: {
          code: 'rate-limited',
          retryable: true,
          retryAfterSec: 45,
        },
        messages: [],
        retryOnly: false,
      },
      inputText: 'algo',
      remainingSecondsSource: 0,
      expected: {
        emptyState: true,
        inputEnabled: true,
        sendEnabled: true,
        retryVisible: false,
        statusBarKey: 'workbench.tutor.status.ready',
        notice: undefined,
        secondsRemaining: 0,
      },
    },
    {
      description:
        'error + rate-limited sin retryAfterSec -> aviso rateLimitedNoTime, input deshabilitado',
      view: {
        status: 'error',
        failure: {
          code: 'rate-limited',
          retryable: true,
        },
        messages: [],
        retryOnly: false,
      },
      inputText: 'algo',
      expected: {
        emptyState: true,
        inputEnabled: false,
        sendEnabled: false,
        retryVisible: false,
        statusBarKey: 'workbench.tutor.status.paused',
        notice: {
          kind: 'warn',
          i18nKey: 'workbench.tutor.rateLimitedNoTime',
        },
      },
    },
    {
      description: 'error + retryOnly (timeout) -> aviso warn + boton repetir, input deshabilitado',
      view: {
        status: 'error',
        failure: {
          code: 'timeout',
          retryable: true,
        },
        messages: [{ role: 'user', content: 'pregunta previa' }],
        retryOnly: true,
      },
      inputText: 'otra',
      expected: {
        emptyState: false,
        inputEnabled: false,
        sendEnabled: false,
        retryVisible: true,
        statusBarKey: 'workbench.tutor.status.paused',
        notice: {
          kind: 'warn',
          i18nKey: 'workbench.tutor.timeout',
        },
      },
    },
    {
      description:
        'error + retryOnly (unavailable) -> aviso info + boton repetir, input deshabilitado',
      view: {
        status: 'error',
        failure: {
          code: 'unavailable',
          retryable: true,
        },
        messages: [{ role: 'user', content: 'pregunta previa' }],
        retryOnly: true,
      },
      inputText: 'otra',
      expected: {
        emptyState: false,
        inputEnabled: false,
        sendEnabled: false,
        retryVisible: true,
        statusBarKey: 'workbench.tutor.status.unavailable',
        notice: {
          kind: 'info',
          i18nKey: 'workbench.tutor.unavailable',
        },
      },
    },
    {
      description:
        'error + retryOnly (result-uncertain) -> aviso warn + boton repetir, input deshabilitado, status uncertain',
      view: {
        status: 'error',
        failure: {
          code: 'result-uncertain',
          retryable: true,
        },
        messages: [{ role: 'user', content: 'pregunta previa' }],
        retryOnly: true,
      },
      inputText: 'otra',
      expected: {
        emptyState: false,
        inputEnabled: false,
        sendEnabled: false,
        retryVisible: true,
        statusBarKey: 'workbench.tutor.status.uncertain',
        notice: {
          kind: 'warn',
          i18nKey: 'workbench.tutor.uncertain',
        },
      },
    },
    {
      description:
        'error + invalid-message -> aviso error bajo input, input habilitado para corregir',
      view: {
        status: 'error',
        failure: {
          code: 'invalid-message',
          retryable: false,
        },
        messages: [],
        retryOnly: false,
      },
      inputText: 'texto largo a corregir',
      expected: {
        emptyState: true,
        inputEnabled: true,
        sendEnabled: true,
        retryVisible: false,
        statusBarKey: 'workbench.tutor.status.ready',
        notice: {
          kind: 'error',
          i18nKey: 'workbench.tutor.invalidMessage',
        },
      },
    },
    {
      description: 'error + denied -> aviso error, input habilitado',
      view: {
        status: 'error',
        failure: {
          code: 'denied',
          retryable: false,
        },
        messages: [],
        retryOnly: false,
      },
      inputText: 'intento',
      expected: {
        emptyState: true,
        inputEnabled: true,
        sendEnabled: true,
        retryVisible: false,
        statusBarKey: 'workbench.tutor.status.unavailable',
        notice: {
          kind: 'error',
          i18nKey: 'workbench.tutor.denied',
        },
      },
    },
    {
      description: 'error + invalid-response -> aviso error, input habilitado',
      view: {
        status: 'error',
        failure: {
          code: 'invalid-response',
          retryable: false,
        },
        messages: [],
        retryOnly: false,
      },
      inputText: 'intento',
      expected: {
        emptyState: true,
        inputEnabled: true,
        sendEnabled: true,
        retryVisible: false,
        statusBarKey: 'workbench.tutor.status.paused',
        notice: {
          kind: 'error',
          i18nKey: 'workbench.tutor.invalidResponse',
        },
      },
    },
    {
      description: 'error + unknown -> aviso error, input habilitado',
      view: {
        status: 'error',
        failure: {
          code: 'unknown',
          retryable: false,
        },
        messages: [],
        retryOnly: false,
      },
      inputText: 'intento',
      expected: {
        emptyState: true,
        inputEnabled: true,
        sendEnabled: true,
        retryVisible: false,
        statusBarKey: 'workbench.tutor.status.paused',
        notice: {
          kind: 'error',
          i18nKey: 'workbench.tutor.unknown',
        },
      },
    },
    {
      description: 'error + offline -> aviso error "Reconectate…", input deshabilitado',
      view: {
        status: 'error',
        failure: {
          code: 'offline',
          retryable: false,
        },
        messages: [],
        retryOnly: false,
      },
      inputText: 'algo',
      expected: {
        emptyState: true,
        inputEnabled: false,
        sendEnabled: false,
        retryVisible: false,
        statusBarKey: 'workbench.tutor.status.unavailable',
        notice: {
          kind: 'error',
          i18nKey: 'workbench.tutor.offline',
        },
      },
    },
    {
      description: 'closed -> panel vacio, aviso info cerrado, input deshabilitado, status closed',
      view: {
        status: 'closed',
        messages: [],
        retryOnly: false,
      },
      inputText: 'algo',
      expected: {
        emptyState: true,
        inputEnabled: false,
        sendEnabled: false,
        retryVisible: false,
        statusBarKey: 'workbench.tutor.status.closed',
        notice: {
          kind: 'info',
          i18nKey: 'workbench.tutor.closed',
        },
      },
    },
    {
      description: 'disabled -> panel vacio, aviso tutor no habilitado, input deshabilitado',
      view: {
        status: 'disabled',
        messages: [],
        retryOnly: false,
      },
      inputText: '',
      expected: {
        emptyState: true,
        inputEnabled: false,
        sendEnabled: false,
        retryVisible: false,
        statusBarKey: 'workbench.tutor.status.closed',
        notice: {
          kind: 'info',
          i18nKey: 'workbench.tutor.denied',
        },
      },
    },
  ];

  it.each(cases)('$description', ({ view, inputText, remainingSecondsSource, expected }) => {
    const vm: TutorViewModel = deriveTutorViewModel(view, inputText ?? '', remainingSecondsSource);

    expect(vm.emptyState).toBe(expected.emptyState);
    expect(vm.inputEnabled).toBe(expected.inputEnabled);
    expect(vm.sendEnabled).toBe(expected.sendEnabled);
    expect(vm.retryVisible).toBe(expected.retryVisible);
    expect(vm.statusBarKey).toBe(expected.statusBarKey);

    if (expected.notice === undefined) {
      expect(vm.notice).toBeUndefined();
    } else {
      expect(vm.notice).toBeDefined();
      expect(vm.notice?.kind).toBe(expected.notice.kind);
      expect(vm.notice?.i18nKey).toBe(expected.notice.i18nKey);
      if (expected.notice.params !== undefined) {
        expect(vm.notice?.params).toEqual(expected.notice.params);
      }
    }

    if (expected.secondsRemaining !== undefined) {
      expect(vm.secondsRemaining).toBe(expected.secondsRemaining);
    }
  });
});

describe('deriveTutorViewModel - dynamic remaining-seconds source (function / fake timers)', () => {
  it('evaluates remaining-seconds dynamically from function', () => {
    let currentRemaining = 30;
    const remainingSecondsSource = () => currentRemaining;

    const rateLimitedView: TutorView = {
      status: 'error',
      failure: {
        code: 'rate-limited',
        retryable: true,
        retryAfterSec: 30,
      },
      messages: [],
      retryOnly: false,
    };

    let vm = deriveTutorViewModel(rateLimitedView, 'test', remainingSecondsSource);
    expect(vm.secondsRemaining).toBe(30);
    expect(vm.inputEnabled).toBe(false);
    expect(vm.notice?.params).toEqual({ time: '0:30' });

    currentRemaining = 5;
    vm = deriveTutorViewModel(rateLimitedView, 'test', remainingSecondsSource);
    expect(vm.secondsRemaining).toBe(5);
    expect(vm.inputEnabled).toBe(false);
    expect(vm.notice?.params).toEqual({ time: '0:05' });

    currentRemaining = 0;
    vm = deriveTutorViewModel(rateLimitedView, 'test', remainingSecondsSource);
    expect(vm.secondsRemaining).toBe(0);
    expect(vm.inputEnabled).toBe(true);
    expect(vm.notice).toBeUndefined();
  });
});
