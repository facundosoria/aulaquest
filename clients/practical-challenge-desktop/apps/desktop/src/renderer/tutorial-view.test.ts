import { afterEach, describe, expect, it, vi } from 'vitest';
import type { TutorialReviewPlan, TutorialView } from '../shared/tutorial';
import { setLocale } from './i18n';
import { familyNames, formatGigabytes, leaveTutorial, tutorialScreenModel } from './tutorial-view';

const GB = 1024 ** 3;

const plan = (overrides: Partial<TutorialReviewPlan> = {}): TutorialReviewPlan => ({
  images: [
    { role: 'toolchain', sizeBytes: 1.2 * GB },
    { role: 'ide', sizeBytes: 0.5 * GB },
  ],
  totalBytes: 1.7 * GB,
  omitted: [],
  includeNodeAndCsharp: true,
  javaAvailable: true,
  ...overrides,
});

afterEach(() => {
  setLocale('es');
});

describe('formatGigabytes', () => {
  it('writes gigabytes with one decimal, in the decimal mark of the language', () => {
    expect(formatGigabytes(1.5 * GB)).toBe('1,5 GB');
    expect(formatGigabytes(2 * GB)).toBe('2,0 GB');
    setLocale('en');
    expect(formatGigabytes(1.5 * GB)).toBe('1.5 GB');
  });

  it('rounds up to the tenth, so the estimate is never below the download', () => {
    expect(formatGigabytes(1.04 * GB)).toBe('1,1 GB');
    expect(formatGigabytes(1 * GB)).toBe('1,0 GB');
  });

  it('shows zero for nothing or for a size that is not a number', () => {
    expect(formatGigabytes(0)).toBe('0,0 GB');
    expect(formatGigabytes(Number.NaN)).toBe('0,0 GB');
  });

  it('never prints a fixed figure: the text follows the size it is given', () => {
    const text = tutorialScreenModel({ kind: 'review', plan: plan({ totalBytes: 3.3 * GB }) })
      .blocks.map((block) => (block.kind === 'text' ? block.text : ''))
      .join(' ');
    expect(text).toContain('3,3 GB');
    expect(text).not.toMatch(/\b2 GB\b/);
  });
});

describe('familyNames', () => {
  it('names the toolchains in the order given', () => {
    expect(familyNames(['java', 'node', 'csharp'])).toBe('Java, Node, C#');
    expect(familyNames([])).toBe('');
  });
});

describe('tutorialScreenModel: review (informed acceptance)', () => {
  it('lists each image by its role with its size, and the total', () => {
    const model = tutorialScreenModel({ kind: 'review', plan: plan() });
    const [list] = model.blocks;
    expect(list).toEqual({
      kind: 'list',
      title: 'Se van a bajar estas imágenes',
      items: ['Herramientas de compilación: 1,2 GB', 'Entorno de edición (IDE): 0,5 GB'],
    });
    expect(model.blocks).toContainEqual({
      kind: 'text',
      text: 'En total ocupan unos 1,7 GB en el disco.',
    });
  });

  it('states what the student is told before saying yes', () => {
    const texts = tutorialScreenModel({ kind: 'review', plan: plan() }).blocks.flatMap((block) =>
      block.kind === 'text' ? [block.text] : [],
    );
    expect(texts.join(' ')).toContain('Docker de tu computadora');
    expect(texts.join(' ')).toContain('contenedores, la red y los volúmenes temporales');
    expect(texts.join(' ')).toContain('Las imágenes quedan para tus desafíos');
    expect(texts.join(' ')).toContain('No genera intentos, entregas, puntajes ni registros');
    expect(texts.join(' ')).toContain('No se envía telemetría y no se usa IA');
  });

  it('names each toolchain by its family, so Java and Node are not both "build tools"', () => {
    const model = tutorialScreenModel({
      kind: 'review',
      plan: plan({
        images: [
          { role: 'ide', sizeBytes: 0.5 * GB },
          { role: 'toolchain', family: 'java', sizeBytes: 1.2 * GB },
          { role: 'toolchain', family: 'node', sizeBytes: 0.4 * GB },
          { role: 'toolchain', family: 'csharp', sizeBytes: 0.6 * GB },
        ],
      }),
    });
    const list = model.blocks.find((block) => block.kind === 'list');
    expect(list).toMatchObject({
      items: [
        'Entorno de edición (IDE): 0,5 GB',
        'Java (Maven): 1,2 GB',
        'Node.js: 0,4 GB',
        'C# (.NET): 0,6 GB',
      ],
    });
  });

  it('falls back to the generic role name for a toolchain without a family', () => {
    const model = tutorialScreenModel({ kind: 'review', plan: plan() });
    const list = model.blocks.find((block) => block.kind === 'list');
    const items = list?.kind === 'list' ? list.items : [];
    expect(items).toContain('Herramientas de compilación: 1,2 GB');
  });

  it('checks the Node and C# box by default, and says what it is set to', () => {
    const checked = tutorialScreenModel({ kind: 'review', plan: plan() });
    expect(checked.blocks).toContainEqual({
      kind: 'check',
      checked: true,
      label: 'Bajar también Node y C#',
    });
    const unchecked = tutorialScreenModel({
      kind: 'review',
      plan: plan({ includeNodeAndCsharp: false }),
    });
    expect(unchecked.blocks).toContainEqual(
      expect.objectContaining({ kind: 'check', checked: false }),
    );
  });

  it('warns about omitted toolchains, without a banner', () => {
    const model = tutorialScreenModel({
      kind: 'review',
      plan: plan({ omitted: ['csharp'] }),
    });
    expect(model.blocks).toContainEqual({
      kind: 'text',
      text: 'No hay imagen disponible para C#: se omite.',
    });
    expect(model.banner).toBeUndefined();
  });

  it('says plainly that the sample cannot run when Java is not available, and still lets the student accept', () => {
    const model = tutorialScreenModel({
      kind: 'review',
      plan: plan({ javaAvailable: false }),
    });
    expect(model.banner).toEqual({
      tone: 'warn',
      role: 'status',
      text: 'Java no está disponible ahora: no vas a poder correr el programa de ejemplo. Igual podés bajar la plataforma y lo que esté disponible.',
    });
    expect(model.actions.map((a) => a.id)).toEqual(['accept', 'leave']);
  });

  it('offers accept as the primary button and cancel to leave', () => {
    const model = tutorialScreenModel({ kind: 'review', plan: plan() });
    expect(model.actions).toEqual([
      { id: 'accept', label: 'Aceptar y empezar', primary: true, disabled: false },
      { id: 'leave', label: 'Cancelar', primary: false, disabled: false },
    ]);
  });
});

describe('tutorialScreenModel: downloading', () => {
  it('reports the images done out of the total, with the current one by role', () => {
    const model = tutorialScreenModel({
      kind: 'downloading',
      done: 1,
      total: 4,
      current: 'ide',
      cancelling: false,
    });
    expect(model.busy).toBe(true);
    expect(model.blocks).toEqual([
      {
        kind: 'progress',
        label: 'Bajando Entorno de edición (IDE)…',
        valueText: 'imagen 2 de 4',
        percent: 25,
        done: 1,
        total: 4,
      },
    ]);
  });

  it('says the images are already there when none has to come down', () => {
    const model = tutorialScreenModel({
      kind: 'downloading',
      done: 4,
      total: 4,
      cancelling: false,
    });
    expect(model.blocks[0]).toMatchObject({
      label: 'Las imágenes ya están descargadas',
      valueText: 'imagen 4 de 4',
      percent: 100,
    });
  });

  it('starts at zero when no image is known yet, and never divides by zero', () => {
    const model = tutorialScreenModel({
      kind: 'downloading',
      done: 0,
      total: 0,
      cancelling: false,
    });
    expect(model.blocks[0]).toMatchObject({
      kind: 'progress',
      percent: 0,
      label: 'Empezando la descarga…',
    });
  });

  it('cancels, and cannot cancel twice while it is cancelling', () => {
    const idle = tutorialScreenModel({ kind: 'downloading', done: 0, total: 2, cancelling: false });
    expect(idle.actions).toEqual([
      { id: 'cancel', label: 'Cancelar', primary: false, disabled: false },
    ]);
    const cancelling = tutorialScreenModel({
      kind: 'downloading',
      done: 1,
      total: 2,
      cancelling: true,
    });
    expect(cancelling.actions[0]).toMatchObject({ id: 'cancel', disabled: true });
    expect(cancelling.blocks).toContainEqual({ kind: 'text', text: 'Cancelando…' });
  });
});

describe('tutorialScreenModel: other states', () => {
  it('unavailable: a session, a restore in progress and a stopped Docker each have their own words', () => {
    const messages = (reason: 'session' | 'restoring' | 'docker') => {
      const model = tutorialScreenModel({ kind: 'unavailable', reason });
      return { banner: model.banner?.text, actions: model.actions.map((a) => a.id) };
    };
    expect(messages('session')).toEqual({
      banner: 'Terminá o cerrá tu intento antes de preparar el equipo.',
      actions: ['leave'],
    });
    expect(messages('restoring').banner).toBe(
      'Esperá un momento: la app todavía está recuperando tu sesión.',
    );
    expect(messages('docker').banner).toBe('Docker no responde. Abrilo y volvé a intentar.');
    expect(tutorialScreenModel({ kind: 'unavailable', reason: 'session' }).banner?.role).toBe(
      'alert',
    );
  });

  it('preparing: the current step as text, no button', () => {
    const steps = (['workspace', 'sample', 'dependencies', 'editor'] as const).map((step) =>
      tutorialScreenModel({ kind: 'preparing', step }),
    );
    expect(steps.map((model) => model.blocks)).toEqual([
      [{ kind: 'text', text: 'Creando el espacio de trabajo…' }],
      [{ kind: 'text', text: 'Copiando el programa de ejemplo…' }],
      [{ kind: 'text', text: 'Instalando las dependencias…' }],
      [{ kind: 'text', text: 'Abriendo el editor…' }],
    ]);
    for (const model of steps) expect(model.actions).toEqual([]);
  });

  it('editor: the practice banner, the three steps and the way out', () => {
    const model = tutorialScreenModel({ kind: 'editor', testsPassed: false });
    expect(model.banner).toEqual({
      tone: 'info',
      role: 'note',
      text: 'Modo práctica — no es un desafío',
    });
    expect(model.blocks).toEqual([
      {
        kind: 'list',
        ordered: true,
        items: [
          'Abrí Greeter.java en el explorador de archivos del editor.',
          'Ejecutá los tests: en la terminal escribí tpi-run maven test.',
          'Mirá los tests: tienen que quedar en verde.',
        ],
      },
      {
        kind: 'checklist',
        items: [{ label: 'Los tests del programa de ejemplo pasaron', done: false }],
      },
    ]);
    expect(model.actions).toEqual([
      { id: 'finish-editor', label: 'Terminar práctica', primary: true, disabled: false },
    ]);
  });

  it('cleaning: working, with nothing to press', () => {
    const model = tutorialScreenModel({ kind: 'cleaning' });
    expect(model.title).toBe('Limpiando…');
    expect(model.busy).toBe(true);
    expect(model.actions).toEqual([]);
  });

  it('editor: the checklist is ticked once the tests passed', () => {
    const model = tutorialScreenModel({ kind: 'editor', testsPassed: true });
    expect(model.blocks).toContainEqual({
      kind: 'checklist',
      items: [{ label: 'Los tests del programa de ejemplo pasaron', done: true }],
    });
  });

  it('finished with verified tests: images ready, tests verified, back and quit apart', () => {
    const model = tutorialScreenModel({
      kind: 'finished',
      families: ['java', 'node'],
      omitted: ['csharp'],
      javaAvailable: true,
      testsVerified: true,
    });
    expect(model.title).toBe('Tu equipo está listo');
    expect(model.blocks).toEqual([
      {
        kind: 'list',
        title: 'Imágenes listas',
        items: ['Plataforma de práctica (editor y servicios)', 'Java', 'Node'],
      },
      { kind: 'text', text: 'Tests del ejemplo: verificados, pasaron en tu equipo.' },
      { kind: 'text', text: 'No hay imagen disponible para C#: se omitió.' },
    ]);
    expect(model.actions).toEqual([
      { id: 'leave', label: 'Volver', primary: true, disabled: false },
      { id: 'quit', label: 'Cerrar la aplicación', primary: false, disabled: false },
    ]);
  });

  it('finished without a test run never says the equipment is ready', () => {
    const model = tutorialScreenModel({
      kind: 'finished',
      families: ['java'],
      omitted: [],
      javaAvailable: true,
      testsVerified: false,
    });
    expect(model.title).toBe('Imágenes listas');
    expect(model.title).not.toBe('Tu equipo está listo');
    expect(model.blocks).toContainEqual({
      kind: 'text',
      text: 'Tests del ejemplo: sin verificar. Corrélos en el editor para comprobarlo.',
    });
  });

  it('finished without Java says the sample could not run', () => {
    const model = tutorialScreenModel({
      kind: 'finished',
      families: [],
      omitted: [],
      javaAvailable: false,
      testsVerified: false,
    });
    expect(model.blocks).toContainEqual({
      kind: 'text',
      text: 'Tests del ejemplo: no se pudieron correr porque Java no está disponible.',
    });
  });

  it('cleanup pending: an alert, a retry of the cleanup and a way back, never "ready"', () => {
    const model = tutorialScreenModel({
      kind: 'cleanup-pending',
      summary: { families: ['java'], omitted: [], javaAvailable: true, testsVerified: true },
    });
    expect(model.title).toBe('Limpieza pendiente');
    expect(model.banner?.role).toBe('alert');
    expect(model.actions).toEqual([
      { id: 'retry-cleanup', label: 'Reintentar limpieza', primary: true, disabled: false },
      { id: 'leave', label: 'Volver', primary: false, disabled: false },
    ]);
    const bare = tutorialScreenModel({ kind: 'cleanup-pending' });
    expect(bare.blocks).toEqual([]);
    expect(bare.title).not.toBe('Tu equipo está listo');
  });

  it('idle: a loading line and a way back', () => {
    const model = tutorialScreenModel({ kind: 'idle' });
    expect(model.lead).toBe('Cargando…');
    expect(model.actions.map((a) => a.id)).toEqual(['leave']);
  });
});

describe('tutorialScreenModel: failed', () => {
  const failed = (reason: string, retry: boolean): TutorialView => ({
    kind: 'failed',
    reason,
    retry,
  });
  const reasons = [
    'network',
    'pull-timeout',
    'registry-unavailable',
    'disk-full',
    'daemon-unavailable',
    'docker-permission',
    'image-not-found',
    'digest-mismatch',
    'lock-unusable',
    'java-not-configured',
    'catalog-unavailable',
    'ide-prepare-failed',
    'ide-launch-failed',
    'workspace-conflict',
    'internal',
  ];

  it('words each known reason on its own, never the raw code', () => {
    const generic = tutorialScreenModel(failed('no-such-code', false)).blocks;
    const texts = reasons.map((reason) => {
      const model = tutorialScreenModel(failed(reason, false));
      expect(model.title).toBe('No se pudo preparar tu equipo');
      const [block] = model.blocks;
      expect(block?.kind).toBe('text');
      const text = block?.kind === 'text' ? block.text : '';
      expect(text).not.toContain(reason);
      expect(text).not.toBe('');
      return text;
    });
    expect(new Set(texts).size).toBe(reasons.length);
    // An unknown reason reads as the generic message.
    expect(generic).toHaveLength(1);
    expect(generic[0]).toMatchObject({ kind: 'text' });
    expect(generic[0]).toHaveProperty('text', expect.stringContaining('Algo falló'));
  });

  it('offers retry first only when the failure allows it, and always a way back', () => {
    expect(tutorialScreenModel(failed('network', true)).actions).toEqual([
      { id: 'retry', label: 'Reintentar', primary: true, disabled: false },
      { id: 'leave', label: 'Volver', primary: false, disabled: false },
    ]);
    expect(tutorialScreenModel(failed('network', false)).actions).toEqual([
      { id: 'leave', label: 'Volver', primary: true, disabled: false },
    ]);
  });
});

describe('tutorialScreenModel in English', () => {
  it('words the practice banner and the review in English', () => {
    setLocale('en');
    const editor = tutorialScreenModel({ kind: 'editor', testsPassed: false });
    expect(editor.banner?.text).toBe('Practice mode — this is not a challenge');
    const review = tutorialScreenModel({ kind: 'review', plan: plan() });
    expect(review.blocks).toContainEqual({
      kind: 'text',
      text: 'Together they take up about 1.7 GB on disk.',
    });
  });
});

describe('leaving the tutorial', () => {
  const setup = (state: () => Promise<TutorialView>, current = true) => {
    const shown: TutorialView[] = [];
    const back = vi.fn();
    const api = { leave: vi.fn(() => Promise.resolve()), state: vi.fn(state) };
    const handlers = {
      isCurrent: () => current,
      show: (view: TutorialView) => shown.push(view),
      back,
    };
    return { api, handlers, shown, back };
  };

  it('goes back once the main process is idle', async () => {
    const h = setup(() => Promise.resolve({ kind: 'idle' }));
    await leaveTutorial(h.api, h.handlers);
    expect(h.back).toHaveBeenCalledTimes(1);
    expect(h.shown).toEqual([{ kind: 'idle' }]);
  });

  it('stays on the retry screen when the IDE did not close', async () => {
    const h = setup(() => Promise.resolve({ kind: 'cleanup-pending' }));
    await leaveTutorial(h.api, h.handlers);
    expect(h.back).not.toHaveBeenCalled();
    expect(h.shown).toEqual([{ kind: 'cleanup-pending' }]);
  });

  it('waits for the leave to finish before it reads the state', async () => {
    const order: string[] = [];
    let release: () => void = () => undefined;
    const api = {
      leave: () =>
        new Promise<void>((resolve) => {
          release = () => {
            order.push('left');
            resolve();
          };
        }),
      state: () => {
        order.push('state');
        return Promise.resolve<TutorialView>({ kind: 'idle' });
      },
    };
    const done = leaveTutorial(api, {
      isCurrent: () => true,
      show: () => undefined,
      back: () => undefined,
    });
    await Promise.resolve();
    expect(order).toEqual([]);
    release();
    await done;
    expect(order).toEqual(['left', 'state']);
  });

  it('does not go back or draw when a newer visit replaced this one', async () => {
    const h = setup(() => Promise.resolve({ kind: 'idle' }), false);
    await leaveTutorial(h.api, h.handlers);
    expect(h.back).not.toHaveBeenCalled();
    expect(h.shown).toEqual([]);
  });

  it('stays where it is when the state cannot be read', async () => {
    const h = setup(() => Promise.reject(new Error('gone')));
    await leaveTutorial(h.api, h.handlers);
    expect(h.back).not.toHaveBeenCalled();
  });
});
