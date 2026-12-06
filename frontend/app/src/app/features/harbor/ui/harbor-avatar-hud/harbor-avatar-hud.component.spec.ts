import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it, beforeEach } from 'vitest';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // already initialized
}

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { sanitizeModularConfig, type AvatarModularConfig } from '../../data-access/avatar-config';
import { SELECTABLE_AVATAR_DANCES } from '../../data-access/avatar-dances';
import { applyArchetype, applyHead, HarborAvatarHudComponent } from './harbor-avatar-hud.component';

describe('applyArchetype', () => {
  it('syncs head/top/pants/shoes to the archetype', () => {
    const next = applyArchetype(sanitizeModularConfig(null), 'Mage');
    expect(next.characterClass).toBe('Mage');
    expect(next.headStyle).toBe('Mage');
    expect(next.topStyle).toBe('Mage');
  });

  it('keeps accessories, pet, hands and colors', () => {
    const base: AvatarModularConfig = {
      ...sanitizeModularConfig(null),
      backItem: 'guitar',
      pet: 'fox',
      rightHandItem: 'sword_1handed.gltf',
      hairColor: '#6b4226',
    };
    const next = applyArchetype(base, 'Ranger');
    expect(next.backItem).toBe('guitar');
    expect(next.pet).toBe('fox');
    expect(next.rightHandItem).toBe('sword_1handed.gltf');
    expect(next.hairColor).toBe('#6b4226');
    expect(next.pantsStyle).toBe('Ranger');
    expect(next.shoesStyle).toBe('Ranger');
  });

  it('sets the beard per class but keeps the mask', () => {
    expect(applyArchetype(sanitizeModularConfig(null), 'Barbarian').beardStyle).toBe('long');
    expect(applyArchetype(sanitizeModularConfig(null), 'Ranger').beardStyle).toBe('short');
    expect(applyArchetype(sanitizeModularConfig(null), 'Mage').beardStyle).toBe('none');
    const masked: AvatarModularConfig = { ...sanitizeModularConfig(null), beardStyle: 'mask' };
    expect(applyArchetype(masked, 'Barbarian').beardStyle).toBe('mask');
  });
});

describe('applyHead', () => {
  it('swaps the head, resets hair and sets the beard per head', () => {
    const next = applyHead({ ...sanitizeModularConfig(null), hairStyle: 'mage' }, 'Barbarian');
    expect(next.headStyle).toBe('Barbarian');
    expect(next.hairStyle).toBe('default');
    expect(next.beardStyle).toBe('long');
    expect(applyHead(sanitizeModularConfig(null), 'Ranger').beardStyle).toBe('short');
  });
});

describe('HarborAvatarHudComponent', () => {
  let fixture: ComponentFixture<HarborAvatarHudComponent>;

  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const railTabs = (): HTMLButtonElement[] =>
    [...root().querySelectorAll('.hud-rail-tab')] as HTMLButtonElement[];
  const cards = (): HTMLButtonElement[] =>
    [...root().querySelectorAll('.hud-item-card')] as HTMLButtonElement[];

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [HarborAvatarHudComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(HarborAvatarHudComponent);
    fixture.componentRef.setInput('config', sanitizeModularConfig(null));
    // The harbor, which plays the dance preview, shows the Emotes tab.
    fixture.componentRef.setInput('showDances', true);
    fixture.detectChanges();
    await fixture.whenStable();
  });

  it('renders the six translated category tabs with pressed state', () => {
    expect(railTabs()).toHaveLength(6);
    expect(
      railTabs()
        .map(tab => tab.textContent)
        .join(' '),
    ).toContain('Cabeza');
    expect(railTabs()[0].getAttribute('aria-pressed')).toBe('true');
    expect(railTabs()[1].getAttribute('aria-pressed')).toBe('false');
  });

  it('keeps all categories and options inline without a second close button', () => {
    fixture.componentRef.setInput('embedded', true);
    fixture.componentRef.setInput('showDances', false);
    fixture.detectChanges();
    expect(root().classList.contains('embedded')).toBe(true);
    expect(root().querySelector('.hud-rail.inline')).not.toBeNull();
    // A host that does not play the preview has no Emotes tab.
    expect(railTabs()).toHaveLength(5);
    expect(cards().length).toBeGreaterThan(0);
    expect(root().querySelector('.hud-top-bar')).toBeNull();
    expect(root().querySelector('.hud-tab-icon, .hud-item-icon, .hud-title-icon')).toBeNull();
  });

  it('keeps the dock editor free of emoji decoration and leaves readable option labels', () => {
    expect(root().querySelector('.hud-tab-icon, .hud-item-icon, .hud-title-icon')).toBeNull();
    expect(cards().some(card => !card.querySelector('.hud-item-label')?.textContent?.trim())).toBe(
      false,
    );
  });

  it('emits categoryFocus and swaps subtabs when switching category', () => {
    const seen: string[] = [];
    fixture.componentInstance.categoryFocus.subscribe(category => seen.push(category));

    railTabs()[1].click();
    fixture.detectChanges();

    expect(seen).toEqual(['body']);
    expect(railTabs()[1].getAttribute('aria-pressed')).toBe('true');
    expect(root().textContent).toContain('Arquetipo');
  });

  it('emits the archetype config when picking a class card', () => {
    const seen: AvatarModularConfig[] = [];
    fixture.componentInstance.configChange.subscribe(config => seen.push(config));

    railTabs()[1].click();
    fixture.detectChanges();
    expect(
      [...root().querySelectorAll('.hud-item-label')].map(label => label.textContent?.trim()),
    ).toContain('Caballero');
    cards()
      .find(card => card.textContent?.includes('Mago'))!
      .click();

    expect(seen).toHaveLength(1);
    expect(seen[0]?.characterClass).toBe('Mage');
    expect(seen[0]?.topStyle).toBe('Mage');
  });

  it('offers a single way out: every choice is already saved, so there is no "close" to discard', () => {
    fixture.detectChanges();
    const actions = root().querySelectorAll('.hud-top-actions generic-button');
    expect(actions).toHaveLength(1);
    expect(actions[0]?.classList).toContain('hud-ready');
  });

  it('emits ready from the ready button', () => {
    let ready = 0;
    fixture.componentInstance.ready.subscribe(() => ready++);

    root().querySelector<HTMLButtonElement>('.hud-ready')!.click();

    expect(ready).toBe(1);
  });

  it('shows hair color swatches with translated names', () => {
    [...root().querySelectorAll('.hud-chip')]
      .find(chip => chip.textContent?.includes('Cabello'))!
      .dispatchEvent(new Event('click'));
    fixture.detectChanges();

    const swatches = [...root().querySelectorAll('.hud-swatch')] as HTMLButtonElement[];
    expect(swatches.length).toBeGreaterThan(0);
    expect(swatches[0].getAttribute('aria-label')).toContain('Original');
  });

  it('lists only the 6 unique 3D shoe models and highlights the canonical mesh for shared archetypes', () => {
    fixture.componentRef.setInput(
      'config',
      applyArchetype(sanitizeModularConfig(null), 'Skeleton_Rogue'),
    );
    railTabs()[1].click();
    fixture.detectChanges();

    [...root().querySelectorAll('.hud-chip')]
      .find(chip => chip.textContent?.includes('Calzado'))!
      .dispatchEvent(new Event('click'));
    fixture.detectChanges();

    const labels = [...root().querySelectorAll('.hud-item-label')].map(el =>
      el.textContent?.trim(),
    );
    expect(labels).toEqual([
      'Caballero',
      'Bárbaro',
      'Mago',
      'Esqueleto guerrero',
      'Esqueleto mago',
      'Maniquí',
    ]);
    const selected = root().querySelector('.hud-item-card[aria-pressed="true"] .hud-item-label');
    expect(selected?.textContent?.trim()).toBe('Esqueleto guerrero');
  });

  it('labels the carousel arrows for assistive tech', () => {
    const arrows = [...root().querySelectorAll('.hud-carousel-arrow')] as HTMLButtonElement[];
    expect(arrows).toHaveLength(2);
    expect(arrows[0].getAttribute('aria-label')).toContain('anteriores');
    expect(arrows[1].getAttribute('aria-label')).toContain('siguientes');
  });

  it('renders the dialogue tab and inputs when showDialogues is enabled', async () => {
    fixture.componentRef.setInput('showDialogues', true);
    fixture.componentRef.setInput('dialogues', ['Hola a todos', 'Bienvenidos']);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(railTabs()).toHaveLength(7);
    const dialogueTab = railTabs().find(tab => tab.textContent?.includes('Diálogo'));
    expect(dialogueTab).toBeDefined();

    dialogueTab!.click();
    fixture.detectChanges();
    await fixture.whenStable();

    const panel = root().querySelector('.hud-dialogue-panel');
    expect(panel).not.toBeNull();

    const textareas = [
      ...root().querySelectorAll<HTMLTextAreaElement>('.hud-dialogue-input textarea'),
    ];
    expect(textareas).toHaveLength(3);
    expect(textareas[0].value).toBe('Hola a todos');
    expect(textareas[1].value).toBe('Bienvenidos');
    expect(textareas[2].value).toBe('');

    textareas[0].value = 'Nuevo mensaje';
    textareas[0].dispatchEvent(new Event('input'));
    fixture.detectChanges();

    expect(fixture.componentInstance.dialogues()[0]).toBe('Nuevo mensaje');
  });

  it('equips a personal dance and requests its preview without changing appearance', () => {
    const changed: AvatarModularConfig[] = [];
    const previews: (string | null)[] = [];
    fixture.componentInstance.configChange.subscribe(value => changed.push(value));
    fixture.componentInstance.danceRequested.subscribe(value => previews.push(value));
    railTabs()
      .find(tab => tab.textContent?.includes('Emotes'))!
      .click();
    fixture.detectChanges();
    expect(cards()).toHaveLength(SELECTABLE_AVATAR_DANCES.length);
    cards()
      .find(card => card.textContent?.includes('Thriller'))!
      .click();
    expect(changed[0]).toEqual({ ...sanitizeModularConfig(null), danceId: 'thriller' });
    expect(previews).toEqual(['thriller']);
  });

  it('equips and previews every emote, including actions and poses', () => {
    const changed: AvatarModularConfig[] = [];
    const previews: (string | null)[] = [];
    fixture.componentInstance.configChange.subscribe(value => changed.push(value));
    fixture.componentInstance.danceRequested.subscribe(value => previews.push(value));
    railTabs()
      .find(tab => tab.textContent?.includes('Emotes'))!
      .click();
    fixture.detectChanges();
    for (const [index, emote] of SELECTABLE_AVATAR_DANCES.entries()) {
      expect(cards()[index].textContent).not.toContain('courses.harbor');
      cards()[index].click();
      expect(changed.at(-1)).toEqual({ ...sanitizeModularConfig(null), danceId: emote.id });
      expect(previews.at(-1)).toBe(emote.id);
    }
  });

  it('allows choosing a dance with reduced motion while keeping the preview still', () => {
    const changed: AvatarModularConfig[] = [];
    const previews: (string | null)[] = [];
    fixture.componentRef.setInput('danceReducedMotion', true);
    fixture.componentInstance.configChange.subscribe(value => changed.push(value));
    fixture.componentInstance.danceRequested.subscribe(value => previews.push(value));
    railTabs()
      .find(tab => tab.textContent?.includes('Emotes'))!
      .click();
    fixture.detectChanges();
    cards()
      .find(card => card.textContent?.includes('Breakdance'))!
      .click();
    expect(changed.at(-1)?.danceId).toBe('breakdance');
    expect(previews).toEqual([]);
    expect(root().textContent).toContain('movimiento reducido');
  });
});
