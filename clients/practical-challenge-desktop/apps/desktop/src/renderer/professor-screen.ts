// Pantalla del profesor: autorar el CONTENIDO de un desafío que ya existe y publicarlo (un solo POST,
// el sync del template). La metadata (id, curso, título, dificultad, tipo, lenguaje) llega de Motor en
// el canje y se muestra de solo lectura; el profesor edita solo la consigna, el starter y los tests.
// El renderer no tiene Node ni hace fetch: todo lo privilegiado (sesión de autoría, publicación,
// diálogos de archivo, descompresión del zip) pasa por `window.tpi.authoring`, y nunca ve el token ni
// una ruta del disco. Qué se muestra en cada estado lo deciden las funciones puras de
// `professor-view.ts`; la validación, `challenge-form.ts`; el árbol, `file-tree.ts`; el editor,
// `code-editor.ts`.
import { AUTHORING_LIMITS } from '@tpi/contracts';
import { ARCHIVE_LIMITS, type ChallengeContext } from '@tpi/core';
import type { AuthoringView, StarterPick, ZipPick } from '../shared/ipc';
import {
  validateChallengeForm,
  type CaseGroup,
  type CaseRow,
  type ChallengeFormValues,
  type FormIssue,
} from './challenge-form';
import { createCodeEditor } from './code-editor';
import { required, requiredButton, requiredFieldset, requiredInput, requiredTextArea } from './dom';
import { browserFileChooser, pickFile } from './file-pick';
import { buildFileTree, type TreeNode } from './file-tree';
import {
  describeAuthoringSession,
  describeProfessorState,
  describeStarterForType,
  describeStarterPick,
  describeZipPick,
  pickInitialFile,
  stateAfterSuccessfulPick,
  type ProfessorState,
} from './professor-view';

export interface ProfessorScreenHooks {
  /** Hay una sesión de autoría en marcha (o falló): hay que mostrar la pantalla del profesor. */
  readonly show: () => void;
  /** El profesor salió o la sesión terminó: hay que volver a la pantalla anterior. */
  readonly leave: () => void;
  /** The page runs in the student's browser: files are picked there and sent as bytes. */
  readonly webMode: boolean;
}

/** Cómo se muestra cada valor del contrato; el valor que viaja es siempre el del contrato. */
const DIFFICULTY_LABEL: Readonly<Record<string, string>> = {
  BASIC: 'Basic',
  MEDIUM: 'Medium',
  ADVANCED: 'Advanced',
};
const TYPE_LABEL: Readonly<Record<string, string>> = {
  ALGORITHMS_WITH_AUTOMATIC_TESTS: 'Algorithms with automatic tests',
  REFACTORING: 'Refactoring',
  TIMED_HACKATHON: 'Timed hackathon',
  ARCHITECTURE_AND_MICROSERVICES_MODELING: 'Architecture and microservices modeling',
  CODE_COMPLETION: 'Code completion',
  BUG_HUNTING: 'Bug hunting',
  BUG_FIXING: 'Bug fixing',
};
const LANGUAGE_LABEL: Readonly<Record<string, string>> = { JAVA: 'Java' };

type CaseFieldName = 'name' | 'input' | 'expectedOutput';
type Control = HTMLInputElement | HTMLTextAreaElement;

/** Cuando el editor está vacío el starter es un solo `Main.java`. */
const DEFAULT_STARTER = 'Main.java';

function make<K extends keyof HTMLElementTagNameMap>(
  tag: K,
  className?: string,
  text?: string,
): HTMLElementTagNameMap[K] {
  const node = document.createElement(tag);
  if (className !== undefined) {
    node.className = className;
  }
  if (text !== undefined) {
    node.textContent = text;
  }
  return node;
}

export function initProfessorScreen(hooks: ProfessorScreenHooks): void {
  const sessionText = required('professor-session-text');
  const exitButton = requiredButton('professor-exit');
  const form = required('challenge-form');
  const fields = requiredFieldset('challenge-fields');
  // Metadata de Motor: solo lectura, se llena del canje.
  const metaFields = {
    challengeId: requiredInput('challenge-id'),
    courseId: requiredInput('challenge-course'),
    title: requiredInput('challenge-title'),
    type: requiredInput('challenge-type'),
    language: requiredInput('challenge-language'),
    difficulty: requiredInput('challenge-difficulty'),
  } as const;
  const statement = requiredTextArea('challenge-statement');
  const starterHost = required('challenge-starter');
  const starterNote = required('challenge-starter-note');
  const starterTypeHint = required('challenge-starter-type-hint');
  const starterCurrent = required('starter-current');
  const starterTree = required('starter-tree');
  const pickStarter = requiredButton('challenge-pick-starter');
  const pickZip = requiredButton('challenge-pick-zip');
  const removeFile = requiredButton('starter-remove');
  const caseLists: Readonly<Record<CaseGroup, HTMLElement>> = {
    public: required('public-cases-list'),
    private: required('private-cases-list'),
  };
  const caseErrors: Readonly<Record<CaseGroup, HTMLElement>> = {
    public: required('public-cases-error'),
    private: required('private-cases-error'),
  };
  const addCase: Readonly<Record<CaseGroup, HTMLButtonElement>> = {
    public: requiredButton('public-cases-add'),
    private: requiredButton('private-cases-add'),
  };
  const panel = required('professor-panel');
  const panelTitle = required('professor-title');
  const panelDetail = required('professor-detail');
  const panelBusy = required('professor-busy');
  const panelItems = required('professor-problems');
  const clear = requiredButton('challenge-clear');
  const submit = requiredButton('challenge-submit');

  const editor = createCodeEditor(starterHost, { ariaLabel: 'Starter code' });

  let state: ProfessorState = { state: 'idle' };
  /** El contexto de Motor del desafío de la sesión; hasta que llega el canje no hay formulario. */
  let context: ChallengeContext | undefined;
  /** Para que los ids de los campos de cada tarjeta no se repitan nunca. */
  let nextCaseId = 1;

  // --- Starter: un proyecto (un Main.java o el árbol de un zip) ---------------------------------

  let project = new Map<string, string>();
  let selected = DEFAULT_STARTER;

  function openSelected(): void {
    // `selected` se fija ANTES: `setValue` dispara el cambio del editor y ese cambio se guarda ahí.
    editor.setValue(project.get(selected) ?? '');
    starterCurrent.textContent = `starter/${selected}`;
  }

  function treeList(nodes: readonly TreeNode[]): HTMLUListElement {
    const list = make('ul');
    for (const node of nodes) {
      const item = make('li');
      if (node.isFile) {
        const button = make('button', 'file-tree__file', node.name);
        button.type = 'button';
        button.setAttribute('aria-current', String(node.path === selected));
        button.addEventListener('click', () => {
          selectFile(node.path);
        });
        item.append(button);
      } else {
        item.append(make('span', 'file-tree__dir', `${node.name}/`), treeList(node.children));
      }
      list.append(item);
    }
    return list;
  }

  function renderTree(): void {
    const multi = project.size > 1;
    starterTree.hidden = !multi;
    removeFile.hidden = !multi;
    starterTree.replaceChildren(multi ? treeList(buildFileTree([...project.keys()])) : '');
  }

  function selectFile(path: string): void {
    selected = path;
    openSelected();
    renderTree();
  }

  function setProject(files: readonly { path: string; content: string }[]): void {
    project = new Map(files.map((file) => [file.path, file.content]));
    if (project.size === 0) {
      project.set(DEFAULT_STARTER, '');
    }
    selected = pickInitialFile([...project.keys()]) ?? DEFAULT_STARTER;
    openSelected();
    renderTree();
  }

  editor.onChange(() => {
    project.set(selected, editor.getValue());
    unmark(starterHost);
  });

  removeFile.addEventListener('click', () => {
    project.delete(selected);
    selected = pickInitialFile([...project.keys()]) ?? DEFAULT_STARTER;
    openSelected();
    renderTree();
  });

  // --- Casos de test: una tarjeta por caso, en su grupo ----------------------------------------

  const cards = (group: CaseGroup): HTMLElement[] => [
    ...caseLists[group].querySelectorAll<HTMLElement>('.case-card'),
  ];

  function caseControl(card: HTMLElement, name: CaseFieldName): Control {
    const node = card.querySelector(`[data-case-field="${name}"]`);
    if (!(node instanceof HTMLInputElement || node instanceof HTMLTextAreaElement)) {
      throw new Error(`Missing field ${name} in a test case card`);
    }
    return node;
  }

  /** Un campo con su etiqueta y el lugar de su error de validación. */
  function field(labelText: string, control: Control, controlId: string): HTMLElement {
    const wrapper = make('div', 'field');
    const label = make('label', undefined, labelText);
    label.htmlFor = controlId;
    control.id = controlId;
    const error = make('p', 'field__error');
    error.hidden = true;
    wrapper.append(label, control, error);
    return wrapper;
  }

  function renumber(group: CaseGroup): void {
    const noun = group === 'public' ? 'Public' : 'Private';
    cards(group).forEach((card, index) => {
      const heading = card.querySelector('.case-card__title');
      if (heading !== null) {
        heading.textContent = `${noun} case ${index + 1}`;
      }
    });
  }

  function addCaseCard(
    group: CaseGroup,
    values: CaseRow = { name: '', input: '', expectedOutput: '' },
  ): void {
    const id = nextCaseId;
    nextCaseId += 1;
    const card = make('article', 'case-card');

    const head = make('header', 'case-card__head');
    const heading = make('h3', 'case-card__title');
    const remove = make('button', 'button button--secondary button--small', 'Remove');
    remove.type = 'button';
    remove.addEventListener('click', () => {
      card.remove();
      renumber(group);
    });
    head.append(heading, remove);

    const name = make('input');
    name.type = 'text';
    name.autocomplete = 'off';
    name.value = values.name;
    name.dataset['caseField'] = 'name';
    name.placeholder = 'For example: two positive numbers';

    const input = make('textarea', 'code');
    input.rows = 4;
    input.value = values.input;
    input.spellcheck = false;
    input.dataset['caseField'] = 'input';
    input.placeholder = 'What the program reads (stdin)';

    const expected = make('textarea', 'code');
    expected.rows = 4;
    expected.value = values.expectedOutput;
    expected.spellcheck = false;
    expected.dataset['caseField'] = 'expectedOutput';
    expected.placeholder = 'What the program must print (stdout)';

    const body = make('div', 'case-card__body');
    const nameField = field('Name', name, `${group}-case-${id}-name`);
    nameField.classList.add('case-card__name');
    body.append(
      nameField,
      field('Input', input, `${group}-case-${id}-input`),
      field('Expected output', expected, `${group}-case-${id}-expected`),
    );
    card.append(head, body);
    caseLists[group].append(card);
    renumber(group);
  }

  function readCases(group: CaseGroup): CaseRow[] {
    return cards(group).map((card) => ({
      name: caseControl(card, 'name').value,
      input: caseControl(card, 'input').value,
      expectedOutput: caseControl(card, 'expectedOutput').value,
    }));
  }

  /** Solo el contenido: la metadata no es parte del formulario. */
  function readForm(): ChallengeFormValues {
    return {
      statement: statement.value,
      starterFiles: [...project.entries()].map(([path, content]) => ({ path, content })),
      publicCases: readCases('public'),
      privateCases: readCases('private'),
    };
  }

  // --- Validación visible --------------------------------------------------------------------

  const staticControls: Readonly<Record<string, HTMLElement>> = {
    statement,
    starterCode: starterHost,
  };

  const errorOf = (control: HTMLElement): HTMLElement | null =>
    control.closest('.field')?.querySelector<HTMLElement>('.field__error') ?? null;

  function mark(control: HTMLElement | undefined, message: string): void {
    if (control === undefined) {
      return;
    }
    control.classList.add('is-invalid');
    const error = errorOf(control);
    if (error !== null) {
      error.textContent = message;
      error.hidden = false;
    }
  }

  function unmark(control: HTMLElement): void {
    control.classList.remove('is-invalid');
    const error = errorOf(control);
    if (error !== null) {
      error.hidden = true;
    }
  }

  function clearMarks(): void {
    form.querySelectorAll<HTMLElement>('.is-invalid').forEach(unmark);
    caseErrors.public.hidden = true;
    caseErrors.private.hidden = true;
  }

  /** Dónde se muestra el problema de un campo: el control mismo, o el grupo entero de casos. */
  function applyIssue(issue: FormIssue): void {
    if (issue.field === 'publicCases' || issue.field === 'privateCases') {
      const group: CaseGroup = issue.field === 'publicCases' ? 'public' : 'private';
      caseErrors[group].textContent = issue.message;
      caseErrors[group].hidden = false;
      return;
    }
    const caseMatch = /^(public|private)\.(\d+)\.(name|input|expectedOutput)$/.exec(issue.field);
    if (caseMatch?.[1] === undefined || caseMatch[2] === undefined || caseMatch[3] === undefined) {
      mark(staticControls[issue.field], issue.message);
      return;
    }
    const group = caseMatch[1] as CaseGroup;
    const card = cards(group)[Number(caseMatch[2])];
    if (card !== undefined) {
      mark(caseControl(card, caseMatch[3] as CaseFieldName), issue.message);
    }
  }

  // Al editar un campo se limpia su marca: el problema ya se está corrigiendo.
  form.addEventListener('input', (event) => {
    if (event.target instanceof HTMLElement) {
      unmark(event.target);
    }
  });

  // --- Estado ---------------------------------------------------------------------------------

  function render(): void {
    const view = describeProfessorState(state);
    panel.className = `ide-panel ide-panel--${view.tone}`;
    panelTitle.textContent = view.title;
    panelDetail.textContent = view.detail;
    panelBusy.hidden = view.tone !== 'busy';
    panelItems.replaceChildren(...view.items.map((item) => make('li', undefined, item)));
    panelItems.hidden = view.items.length === 0;
    fields.disabled = !view.actions.editCases;
    editor.setReadOnly(!view.actions.editCases);
    pickStarter.disabled = !view.actions.pickStarter;
    pickZip.disabled = !view.actions.pickStarter;
    clear.disabled = !view.actions.clear;
    submit.disabled = !view.actions.submit;
  }

  /** Vuelve el contenido al principio: la consigna se precarga con la de Motor, si vino. */
  function reset(): void {
    statement.value = context?.statement ?? '';
    for (const group of ['public', 'private'] as const) {
      caseLists[group].replaceChildren();
    }
    addCaseCard('public');
    setProject([{ path: DEFAULT_STARTER, content: '' }]);
    starterNote.textContent = '';
    clearMarks();
    state = { state: 'idle' };
    render();
  }

  /** Publica el contenido: UN solo POST (el sync del template al desafío de la sesión). */
  async function publish(): Promise<void> {
    clearMarks();
    const validation = validateChallengeForm(readForm());
    if (!validation.ok) {
      validation.issues.forEach(applyIssue);
      state = { state: 'invalid', problems: validation.problems };
      render();
      return;
    }
    state = {
      state: 'sending',
      ...(context === undefined ? {} : { challengeId: context.challengeId }),
    };
    render();
    try {
      const result = await window.tpi.authoring.publish({ content: validation.content });
      state = result.ok
        ? {
            state: 'ok',
            title: context?.title ?? '',
            result: {
              challengeId: result.challengeId,
              commitSha: result.commitSha,
              branch: result.branch,
              committedAt: result.committedAt,
              summary: result.summary,
            },
          }
        : { state: 'error', failure: result.failure, step: result.step };
    } catch {
      state = { state: 'error', failure: { reason: 'network', timedOut: false } };
    }
    render();
  }

  // --- Starter: escribir, cargar un .java o subir un proyecto .zip -----------------------------

  function notify(text: string): void {
    state = { state: 'invalid', problems: [text] };
    render();
  }

  // In web mode there is no system dialog: the browser picks the file and sends its bytes.
  const chooseFile = browserFileChooser(document);

  async function requestStarter(): Promise<StarterPick> {
    if (!hooks.webMode) {
      return window.tpi.authoring.pickStarter();
    }
    const file = await pickFile(
      { accept: '.java', maxBytes: AUTHORING_LIMITS.maxStarterBytes },
      { chooseFile },
    );
    switch (file.kind) {
      case 'canceled':
        return { kind: 'canceled' };
      case 'too-large':
        return { kind: 'too-large', maxBytes: AUTHORING_LIMITS.maxStarterBytes };
      case 'unreadable':
        return { kind: 'invalid', reason: 'unreadable' };
      case 'file':
        return window.tpi.authoring.pickStarter({ name: file.name, base64: file.base64 });
    }
  }

  async function requestZip(): Promise<ZipPick> {
    if (!hooks.webMode) {
      return window.tpi.authoring.pickZip();
    }
    const file = await pickFile(
      { accept: '.zip', maxBytes: ARCHIVE_LIMITS.maxArchiveBytes },
      { chooseFile },
    );
    switch (file.kind) {
      case 'canceled':
        return { kind: 'canceled' };
      case 'too-large':
        return { kind: 'rejected', reason: 'archive-too-large' };
      case 'unreadable':
        return { kind: 'rejected', reason: 'unreadable' };
      case 'file':
        return window.tpi.authoring.pickZip({ name: file.name, base64: file.base64 });
    }
  }

  async function loadStarter(): Promise<void> {
    try {
      const pick = await requestStarter();
      if (pick.kind === 'picked') {
        setProject([{ path: pick.name, content: pick.content }]);
        starterNote.textContent = `Loaded ${pick.name}.`;
        state = stateAfterSuccessfulPick(state);
        render();
        return;
      }
      const problem = describeStarterPick(pick);
      if (problem !== undefined) {
        notify(problem);
      }
    } catch {
      notify('The file could not be read.');
    }
  }

  async function loadZip(): Promise<void> {
    let pick: ZipPick;
    try {
      pick = await requestZip();
    } catch {
      pick = { kind: 'rejected', reason: 'unreadable' };
    }
    const outcome = describeZipPick(pick);
    switch (outcome.kind) {
      case 'load':
        setProject(outcome.files);
        starterNote.textContent = outcome.note;
        state = stateAfterSuccessfulPick(state);
        render();
        break;
      case 'message':
        notify(outcome.text);
        break;
      case 'none':
        break;
    }
  }

  // --- Sesión de autoría (deep link o botón de dev) -------------------------------------------

  /** Muestra la metadata que entregó Motor, de solo lectura. */
  function showContext(challenge: ChallengeContext): void {
    metaFields.challengeId.value = challenge.challengeId;
    metaFields.courseId.value = challenge.courseId;
    metaFields.title.value = challenge.title;
    metaFields.type.value = TYPE_LABEL[challenge.type] ?? challenge.type;
    metaFields.language.value = LANGUAGE_LABEL[challenge.language] ?? challenge.language;
    metaFields.difficulty.value = DIFFICULTY_LABEL[challenge.difficulty] ?? challenge.difficulty;
    const typeHint = describeStarterForType(challenge.type);
    starterTypeHint.textContent = typeHint ?? '';
    starterTypeHint.hidden = typeHint === undefined;
  }

  function renderSession(view: AuthoringView): void {
    const screen = describeAuthoringSession(view);
    sessionText.textContent = `${screen.title}. ${screen.detail}`;
    form.hidden = !screen.showForm;
    if (view.kind === 'active') {
      // Un canje nuevo es otro desafío: se vuelve a empezar con su metadata y su consigna.
      const changed = context?.challengeId !== view.challenge.challengeId;
      context = view.challenge;
      showContext(view.challenge);
      if (changed) {
        reset();
      }
    } else {
      context = undefined;
    }
    if (view.kind === 'none') {
      hooks.leave();
    } else {
      hooks.show();
    }
  }

  for (const group of ['public', 'private'] as const) {
    addCase[group].addEventListener('click', () => {
      addCaseCard(group);
      caseErrors[group].hidden = true;
    });
  }
  pickStarter.addEventListener('click', () => {
    void loadStarter();
  });
  pickZip.addEventListener('click', () => {
    void loadZip();
  });
  clear.addEventListener('click', reset);
  submit.addEventListener('click', () => {
    void publish();
  });
  form.addEventListener('submit', (event) => {
    // Enter dentro de un campo no navega: publicar es solo por el botón.
    event.preventDefault();
  });
  exitButton.addEventListener('click', () => {
    window.tpi.authoring.end().then(renderSession, () => undefined);
  });

  // El progreso es un solo paso; sirve para mostrar el desafío al que se sube.
  window.tpi.authoring.onPublishProgress((progress) => {
    if (state.state === 'sending') {
      state = { state: 'sending', challengeId: progress.challengeId };
      render();
    }
  });

  window.tpi.authoring.onState(renderSession);
  reset();
  void window.tpi.authoring.state().then(renderSession, () => undefined);
}
