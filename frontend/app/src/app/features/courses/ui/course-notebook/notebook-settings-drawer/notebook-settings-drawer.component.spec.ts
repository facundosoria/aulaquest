import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { By } from '@angular/platform-browser';

import { GenericConfirmModal, GenericDrawer, GenericSelect, GenericSwitch } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import {
  NotebookKeyModel,
  NotebookProfile,
  NotebookProfileInput,
} from '../../../data-access/notebook.models';
import {
  NotebookProfileRestore,
  NotebookSettingsChanges,
  NotebookSettingsDrawerComponent,
  blankDraft,
  isBlank,
  draftFromProfile,
  profileInput,
} from './notebook-settings-drawer.component';

const saved: NotebookProfile = {
  displayName: 'Profe Ana',
  tone: 'encouraging',
  teachingStyle: 'examples',
  depth: 'advanced',
  answerLength: 'brief',
  instructions: 'Explicame con ejemplos de Java.',
  source: 'conversation',
  options: {
    tone: ['friendly', 'formal', 'encouraging', 'direct'],
    teachingStyle: ['step_by_step', 'examples', 'analogies', 'socratic'],
    depth: ['basic', 'intermediate', 'advanced'],
    answerLength: ['brief', 'normal'],
  },
  limits: { maxNameChars: 40, maxInstructionsChars: 500 },
};

describe('notebook settings drafts', () => {
  it('copies the saved profile, off in a conversation and fixed on in the default one', () => {
    expect(draftFromProfile(saved, true)).toEqual({
      displayName: 'Profe Ana',
      tone: 'encouraging',
      teachingStyle: 'examples',
      depth: 'advanced',
      answerLength: 'brief',
      instructions: 'Explicame con ejemplos de Java.',
      saveAsDefault: false,
    });
    expect(draftFromProfile(saved, false).saveAsDefault).toBe(true);
    // A conversation that inherits the default does not save over it unless the student says so.
    expect(draftFromProfile({ ...saved, source: 'default' }, true).saveAsDefault).toBe(false);
  });

  it('restarts from scratch: no name, no instructions, no option chosen, the switch as it was', () => {
    const current = draftFromProfile(saved, true);
    expect(blankDraft(current)).toEqual({
      displayName: '',
      tone: '',
      teachingStyle: '',
      depth: '',
      answerLength: '',
      instructions: '',
      saveAsDefault: false,
    });
    expect(blankDraft({ ...current, saveAsDefault: true }).saveAsDefault).toBe(true);
    expect(isBlank(blankDraft(current))).toBe(true);
    expect(isBlank(current)).toBe(false);
  });

  it('leaves out what is empty or not chosen, and asks for the default only when on', () => {
    const draft = { ...blankDraft(draftFromProfile(saved, true)), saveAsDefault: true };
    expect(profileInput(draft, true)).toEqual({ saveAsDefault: true });
    expect(profileInput(draft, false)).toEqual({});
    expect(profileInput({ ...draft, tone: 'formal' }, false)).toEqual({ tone: 'formal' });
  });
});

describe('NotebookSettingsDrawerComponent', () => {
  let fixture: ComponentFixture<NotebookSettingsDrawerComponent>;
  const body = (): HTMLElement => document.body;
  const text = (): string => (body().textContent ?? '').replace(/\s+/g, ' ');
  const buttonNamed = (name: string): HTMLButtonElement | undefined =>
    [...body().querySelectorAll<HTMLButtonElement>('button')].find(
      button => button.textContent?.trim() === name,
    );
  const pressed = (): string[] =>
    [...body().querySelectorAll<HTMLButtonElement>('button[aria-pressed="true"]')].map(
      button => button.textContent?.trim() ?? '',
    );
  const confirms = (): GenericConfirmModal[] =>
    fixture.debugElement
      .queryAll(By.directive(GenericConfirmModal))
      .map(item => item.componentInstance as GenericConfirmModal);

  function render(inputs: Record<string, unknown> = {}): void {
    fixture = TestBed.createComponent(NotebookSettingsDrawerComponent);
    const all = { profile: saved, inConversation: true, open: true, ...inputs };
    for (const [name, value] of Object.entries(all)) fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
  }

  /** Through the model, as the page does with `[(open)]`: the input may already say `true`. */
  function setOpen(open: boolean): void {
    fixture.componentInstance.open.set(open);
    fixture.detectChanges();
  }

  function click(name: string): void {
    const button = buttonNamed(name);
    expect(button).toBeDefined();
    button!.click();
    fixture.detectChanges();
  }

  beforeEach(() =>
    TestBed.configureTestingModule({
      imports: [NotebookSettingsDrawerComponent],
      providers: [provideSpanishI18n()],
    }),
  );

  afterEach(() => fixture?.destroy());

  it('shows the two tabs, the options as same-width buttons and Cancelar/Guardar', () => {
    render();
    expect(text()).toContain('Configuración');
    expect(buttonNamed('Asistente')).toBeDefined();
    expect(buttonNamed('Key y modelo')).toBeDefined();
    expect(pressed()).toEqual(['Motivador', 'Con ejemplos', 'Avanzada', 'Breves']);
    expect(text()).toContain('Opcional. Cómo se presenta el asistente.');
    expect(buttonNamed('Cancelar')).toBeDefined();
    expect(buttonNamed('Guardar')).toBeDefined();
    expect(text().toLowerCase()).not.toContain('agente');
  });

  it('drops the draft on Cancelar, and opens again with what is saved', () => {
    render();
    click('Formal');
    expect(pressed()).toContain('Formal');
    click('Cancelar');
    expect(fixture.componentInstance.open()).toBe(false);
    setOpen(true);
    expect(pressed()).toContain('Motivador');
    expect(pressed()).not.toContain('Formal');
  });

  it('drops the draft when the drawer closes by its X, Esc or a click outside', () => {
    render();
    click('Directo');
    // The X, Esc and the backdrop all close the kit drawer through `openChange`.
    const drawer = fixture.debugElement.query(By.directive(GenericDrawer))
      .componentInstance as GenericDrawer;
    drawer.open.set(false);
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toBe(false);
    setOpen(true);
    expect(pressed()).toContain('Motivador');
  });

  it('sends only on Guardar, and closes without sending when nothing changed', () => {
    render();
    const sent: NotebookProfileInput[] = [];
    fixture.componentInstance.save.subscribe(change => {
      if (change.profile) sent.push(change.profile);
    });
    click('Guardar');
    expect(sent).toEqual([]);
    expect(fixture.componentInstance.open()).toBe(false);

    setOpen(true);
    click('Directo');
    click('Guardar');
    expect(sent).toEqual([
      {
        displayName: 'Profe Ana',
        tone: 'direct',
        teachingStyle: 'examples',
        depth: 'advanced',
        answerLength: 'brief',
        instructions: 'Explicame con ejemplos de Java.',
      },
    ]);
  });

  it('marks the chosen option, and leaves it unchosen when touched again', () => {
    render();
    const motivador = (): HTMLButtonElement => buttonNamed('Motivador')!;
    expect(motivador().getAttribute('aria-pressed')).toBe('true');
    // The kit marks a secondary button pressed only in bold: the chosen one is the primary.
    expect(motivador().className).toContain('tpi-btn-primary');
    expect(buttonNamed('Formal')!.className).toContain('tpi-btn-secondary');
    click('Motivador');
    expect(pressed()).not.toContain('Motivador');
    expect(motivador().className).toContain('tpi-btn-secondary');
  });

  it('asks before restarting from scratch, and drops what was saved only on Guardar', () => {
    render();
    const sent: NotebookProfileInput[] = [];
    const restored: NotebookProfileRestore[] = [];
    fixture.componentInstance.save.subscribe(change => {
      if (change.profile) sent.push(change.profile);
    });
    fixture.componentInstance.save.subscribe(change => {
      if (change.restore) restored.push(change.restore);
    });
    click('Restablecer de cero');
    const [reset] = confirms();
    expect(reset.open()).toBe(true);
    expect(reset.title()).toBe('¿Restablecer de cero?');
    expect(reset.message()).toContain('Se borra lo propio de esta conversación.');
    reset.confirmed.emit();
    fixture.detectChanges();
    expect(pressed()).toEqual([]);
    expect(sent).toEqual([]);
    expect(restored).toEqual([]);
    // Nothing left to clear.
    expect(buttonNamed('Restablecer de cero')?.disabled).toBe(true);
    click('Guardar');
    // Not a blank profile saved: the conversation inherits the default again.
    expect(sent).toEqual([]);
    expect(restored).toEqual([{ everywhere: false, ownProfile: true }]);
  });

  it('tells a conversation that inherits that only "Usar en todas" goes back to the base', () => {
    render({ profile: { ...saved, source: 'default' } });
    const restored: NotebookProfileRestore[] = [];
    fixture.componentInstance.save.subscribe(change => {
      if (change.restore) restored.push(change.restore);
    });
    click('Restablecer de cero');
    const [reset] = confirms();
    expect(reset.message()).toContain('ya usa la configuración de todas tus conversaciones');
    reset.confirmed.emit();
    fixture.detectChanges();
    click('Guardar');
    // Nothing of its own to drop: the drawer stays open and says what to do.
    expect(restored).toEqual([]);
    expect(fixture.componentInstance.open()).toBe(true);
    expect(text()).toContain('no hay nada propio para borrar');

    const toggle = fixture.debugElement.query(By.directive(GenericSwitch))
      .componentInstance as GenericSwitch;
    toggle.checked.set(true);
    fixture.detectChanges();
    expect(text()).not.toContain('no hay nada propio para borrar');
    click('Guardar');
    expect(restored).toEqual([{ everywhere: true, ownProfile: false }]);
  });

  it('drops the default too when restarting the default conversation', () => {
    render({ inConversation: false, profile: { ...saved, source: 'default' } });
    const restored: NotebookProfileRestore[] = [];
    fixture.componentInstance.save.subscribe(change => {
      if (change.restore) restored.push(change.restore);
    });
    click('Restablecer de cero');
    const [reset] = confirms();
    expect(reset.message()).toContain('el asistente vuelve a su configuración de base');
    reset.confirmed.emit();
    fixture.detectChanges();
    click('Guardar');
    expect(restored).toEqual([{ everywhere: true, ownProfile: false }]);
  });

  it('offers restarting from scratch only when something is written or chosen', () => {
    render({ profile: { ...saved, displayName: null, instructions: null } });
    expect(buttonNamed('Restablecer de cero')?.disabled).toBe(false);
    for (const option of ['Motivador', 'Con ejemplos', 'Avanzada', 'Breves']) click(option);
    expect(pressed()).toEqual([]);
    expect(buttonNamed('Restablecer de cero')?.disabled).toBe(true);
  });

  it('maps the switch to saving as the default, fixed on in the default conversation', () => {
    render();
    const sent: NotebookProfileInput[] = [];
    fixture.componentInstance.save.subscribe(change => {
      if (change.profile) sent.push(change.profile);
    });
    const toggle = fixture.debugElement.query(By.directive(GenericSwitch))
      .componentInstance as GenericSwitch;
    expect(toggle.label()).toBe('Usar en todas mis conversaciones');
    expect(toggle.hint()).toBe('Si está apagado, solo vale para esta conversación.');
    expect(toggle.checked()).toBe(false);
    toggle.checked.set(true);
    fixture.detectChanges();
    click('Guardar');
    expect(sent[0]).toMatchObject({ saveAsDefault: true });

    fixture.destroy();
    render({ inConversation: false });
    const fixed = fixture.debugElement.query(By.directive(GenericSwitch))
      .componentInstance as GenericSwitch;
    expect(fixed.checked()).toBe(true);
    expect(fixed.disabled()).toBe(true);
  });

  /** The radio of a key option, by its value. */
  const radio = (value: string): HTMLInputElement =>
    [...body().querySelectorAll<HTMLInputElement>('input[type="radio"]')].find(
      input => input.value === value,
    )!;

  function chooseKey(value: string): void {
    radio(value).click();
    fixture.detectChanges();
  }

  function saves(): NotebookSettingsChanges[] {
    const changes: NotebookSettingsChanges[] = [];
    fixture.componentInstance.save.subscribe(change => changes.push(change));
    return changes;
  }

  const usable = {
    keyChoiceEnabled: true,
    hasOwnKey: true,
    courseKeySummary: 'Interacciones 34/40 · créditos 12.50',
  };

  it('offers both keys with a usable own key, with its daily cap and "Tus keys"', () => {
    render({ ...usable, keySource: 'student', ownDailyLimit: 200 });
    click('Key y modelo');
    expect(text()).toContain('Interacciones 34/40 · créditos 12.50');
    expect(text()).toContain('Sin interacciones del curso ni créditos · tope diario 200');
    expect(text()).toContain('Cambiar de key no reinicia tus interacciones del período.');
    expect(text()).toContain('Tus keys');
    expect(radio('student').checked).toBe(true);
    expect(radio('student').getAttribute('aria-disabled')).not.toBe('true');
    expect(buttonNamed('Restablecer de cero')).toBeUndefined();
  });

  it('says no cap when the backend does not tell the daily cap of the own key', () => {
    render({ ...usable, keySource: 'course' });
    click('Key y modelo');
    expect(text()).toContain('Sin interacciones del curso ni créditos');
    expect(text()).not.toContain('tope diario');
  });

  it('sends only the key when only the key changed, and both when the profile changed too', () => {
    render({ ...usable, keySource: 'course', keyReason: 'CHOSEN_COURSE' });
    const changes = saves();
    click('Key y modelo');
    chooseKey('student');
    click('Guardar');
    expect(changes).toEqual([{ key: 'student' }]);

    fixture.destroy();
    render({ ...usable, keySource: 'course' });
    const both = saves();
    click('Directo');
    click('Key y modelo');
    chooseKey('student');
    click('Guardar');
    expect(both).toHaveLength(1);
    expect(both[0].key).toBe('student');
    expect(both[0].profile?.tone).toBe('direct');
  });

  it('goes back to the key shown on opening: nothing is sent for it', () => {
    render({ ...usable, keySource: 'student' });
    const changes = saves();
    click('Key y modelo');
    chooseKey('course');
    chooseKey('student');
    click('Guardar');
    expect(changes).toEqual([]);
    expect(fixture.componentInstance.open()).toBe(false);
  });

  it.each([
    [{ hasOwnKey: false, keyReason: 'NO_KEY' }, 'Todavía no cargaste una key en tu perfil.'],
    [
      { keyReason: 'PROVIDER_MISMATCH', courseProviders: 'Anthropic' },
      'Tu key no sirve para el modelo de este curso. Necesitás una key de: Anthropic.',
    ],
    [{ keyReason: 'NO_COURSE_MODEL' }, 'El curso todavía no tiene un modelo para el cuaderno.'],
    [{ keyReason: 'SWITCH_OFF' }, 'En este curso tu docente no permite usar keys propias.'],
  ])('keeps the own key out of reach and says why: %o', (inputs, reason) => {
    // Even a student who had chosen their key sees the course key, the one that answers.
    render({ ...usable, keySource: 'student', ...inputs });
    const changes = saves();
    click('Key y modelo');
    expect(text()).toContain(reason);
    expect(radio('student').getAttribute('aria-disabled')).toBe('true');
    expect(radio('course').checked).toBe(true);
    expect(text()).toContain('Administrar mis keys');
    chooseKey('student');
    click('Guardar');
    expect(changes).toEqual([]);
  });

  it('never leaves a failing own key on its own: it stays chosen until the student says', () => {
    render({ ...usable, keySource: 'student', keyReason: 'KEY_FAILING' });
    const changes = saves();
    click('Key y modelo');
    expect(radio('student').checked).toBe(true);
    expect(text()).toContain('No responde');
    expect(text()).toContain('Tu key no está respondiendo.');
    expect(text()).toContain('Nunca cambiamos de key por vos.');
    click('Guardar');
    expect(changes).toEqual([]);

    setOpen(true);
    click('Key y modelo');
    chooseKey('course');
    expect(text()).not.toContain('Nunca cambiamos de key por vos.');
    click('Guardar');
    expect(changes).toEqual([{ key: 'course' }]);
  });

  it('only shows the key while the flag is off', () => {
    render({ ...usable, keyChoiceEnabled: false, keySource: 'course' });
    const changes = saves();
    click('Key y modelo');
    expect(text()).not.toContain('Pronto vas a poder elegir');
    chooseKey('student');
    click('Guardar');
    expect(changes).toEqual([]);
  });

  it('opens on the key when asked, and saves the key with a profile that could not be read', () => {
    render({ ...usable, keySource: 'student', startTab: 'key', profile: undefined });
    const changes = saves();
    expect(text()).toContain('Con qué key responde');
    chooseKey('course');
    click('Guardar');
    expect(changes).toEqual([{ key: 'course' }]);
  });

  const groq: NotebookKeyModel = {
    deploymentId: 'd-groq',
    modelId: 'llama-3.3-70b',
    displayName: 'llama-3.3-70b',
    provider: 'groq',
    providerLabel: 'Groq',
  };
  const opencode: NotebookKeyModel = {
    deploymentId: 'd-open',
    modelId: 'qwen3-coder',
    displayName: 'qwen3-coder',
    provider: 'opencode',
    providerLabel: 'OpenCode',
  };
  const modelSelect = (): GenericSelect | undefined =>
    fixture.debugElement.query(By.directive(GenericSelect))?.componentInstance as
      GenericSelect | undefined;

  function pickModel(value: string): void {
    fixture.debugElement
      .query(By.directive(GenericSelect))
      .triggerEventHandler('valueChange', value);
    fixture.detectChanges();
  }

  it('offers the models of the own key, "Predeterminado" first, only with the own key chosen', () => {
    render({ ...usable, keySource: 'course', studentModels: [groq] });
    click('Key y modelo');
    expect(modelSelect()).toBeUndefined();
    chooseKey('student');
    expect(modelSelect()?.options()).toEqual([
      { value: '', label: 'Predeterminado' },
      { value: 'd-groq', label: 'llama-3.3-70b' },
    ]);
  });

  it('names the provider of each model only when they run on more than one', () => {
    render({ ...usable, keySource: 'student', studentModels: [groq, opencode] });
    click('Key y modelo');
    expect(
      modelSelect()
        ?.options()
        .map(option => option.label),
    ).toEqual(['Predeterminado', 'Groq · llama-3.3-70b', 'OpenCode · qwen3-coder']);
  });

  it('shows no model to pick without models', () => {
    render({ ...usable, keySource: 'student' });
    click('Key y modelo');
    expect(modelSelect()).toBeUndefined();
  });

  it('sends the model picked, even with a profile that could not be read', () => {
    render({ ...usable, keySource: 'student', studentModels: [groq], profile: undefined });
    const changes = saves();
    click('Key y modelo');
    expect(buttonNamed('Guardar')?.disabled).toBe(true);
    pickModel('d-groq');
    expect(buttonNamed('Guardar')?.disabled).toBe(false);
    click('Guardar');
    expect(changes).toEqual([{ model: { deploymentId: 'd-groq' } }]);
  });

  it('starts on "Predeterminado" without a choice, with nothing to save', () => {
    render({ ...usable, keySource: 'student', studentModels: [groq], chosenModelId: null });
    click('Key y modelo');
    expect(modelSelect()?.value()).toBe('');
    expect(buttonNamed('Guardar')?.disabled).toBe(true);
  });

  it('sends a model picked over "Predeterminado", even the one that answers by default', () => {
    render({ ...usable, keySource: 'student', studentModels: [groq], chosenModelId: null });
    const changes = saves();
    click('Key y modelo');
    pickModel('d-groq');
    expect(buttonNamed('Guardar')?.disabled).toBe(false);
    click('Guardar');
    expect(changes).toEqual([{ model: { deploymentId: 'd-groq' } }]);
  });

  it('starts on the model chosen, and sends null when going back to "Predeterminado"', () => {
    render({ ...usable, keySource: 'student', studentModels: [groq], chosenModelId: 'd-groq' });
    const changes = saves();
    click('Key y modelo');
    expect(modelSelect()?.value()).toBe('d-groq');
    pickModel('');
    click('Guardar');
    expect(changes).toEqual([{ model: { deploymentId: null } }]);
  });

  it('follows a chosen model that arrives after opening, and sends no model nobody picked', () => {
    render({ ...usable, keySource: 'student', profile: undefined });
    const changes = saves();
    click('Key y modelo');
    fixture.componentRef.setInput('studentModels', [groq]);
    fixture.componentRef.setInput('chosenModelId', 'd-groq');
    fixture.detectChanges();
    expect(modelSelect()?.value()).toBe('d-groq');
    expect(buttonNamed('Guardar')?.disabled).toBe(true);

    pickModel('');
    // A later read of the list does not undo what the student picked.
    fixture.componentRef.setInput('studentModels', [groq, opencode]);
    fixture.componentRef.setInput('chosenModelId', 'd-open');
    fixture.detectChanges();
    expect(modelSelect()?.value()).toBe('');
    click('Guardar');
    expect(changes).toEqual([{ model: { deploymentId: null } }]);
  });

  it('sends the key and its model together, and no model when the course key is chosen', () => {
    render({ ...usable, keySource: 'course', studentModels: [groq] });
    const both = saves();
    click('Key y modelo');
    chooseKey('student');
    pickModel('d-groq');
    click('Guardar');
    expect(both).toEqual([{ key: 'student', model: { deploymentId: 'd-groq' } }]);

    fixture.destroy();
    render({ ...usable, keySource: 'student', studentModels: [groq] });
    const keyOnly = saves();
    click('Key y modelo');
    pickModel('d-groq');
    chooseKey('course');
    click('Guardar');
    expect(keyOnly).toEqual([{ key: 'course' }]);
  });

  it('asks before leaving for the keys in the profile', () => {
    render({ keySource: 'student', hasOwnKey: true });
    let left = 0;
    fixture.componentInstance.manageKeys.subscribe(() => left++);
    click('Key y modelo');
    click('Administrar mis keys');
    const leave = confirms()[1];
    expect(leave.open()).toBe(true);
    expect(leave.title()).toBe('¿Salir de la configuración?');
    expect(leave.confirmLabel()).toBe('Ir a mis keys');
    expect(left).toBe(0);
    leave.confirmed.emit();
    expect(left).toBe(1);
  });

  it('tells a profile that could not be read, and asks to read it again', () => {
    render({ profile: undefined, profileFailed: true });
    let reloads = 0;
    fixture.componentInstance.reloadProfile.subscribe(() => reloads++);
    expect(text()).toContain('No pudimos cargar el perfil.');
    click('Reintentar');
    expect(reloads).toBe(1);
  });
});
