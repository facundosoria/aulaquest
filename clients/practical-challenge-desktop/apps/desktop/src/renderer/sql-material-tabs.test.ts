// @vitest-environment jsdom
import { describe, expect, it, vi } from 'vitest';
import type { SqlGitAttemptView } from '@tpi/contracts';
import { buildTabs, createMaterialTabs } from './sql-material-tabs';

const view = {
  statement: 'First paragraph.\n\nSecond paragraph.',
  kind: 'QUERY',
  schema: 'CREATE TABLE t (a INT)',
  visible_dataset: { id: 'visible', seed: 'INSERT INTO t VALUES (1)' },
  visible_tables: [
    {
      name: 't',
      columns: [{ name: 'a', type: 'INT', primary_key: true, nullable: false, references: null }],
      rows: [[1]],
      row_count: 40,
      truncated: true,
    },
  ],
} as unknown as SqlGitAttemptView;

function mount() {
  const tabs = createMaterialTabs(buildTabs(view));
  document.body.replaceChildren(tabs.element);
  const buttons = [...tabs.element.querySelectorAll<HTMLButtonElement>('[role="tab"]')];
  const panels = [...tabs.element.querySelectorAll<HTMLElement>('[role="tabpanel"]')];
  return { tabs, buttons, panels };
}
const press = (node: HTMLElement, key: string): void => {
  node.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }));
};

describe('material tabs', () => {
  it('has the four tabs with the ARIA tab pattern and only the first panel visible', () => {
    const { buttons, panels } = mount();

    expect(buttons.map((b) => b.textContent)).toEqual([
      'Enunciado',
      'Tablas',
      'Relaciones',
      'Esquema',
    ]);
    expect(buttons.map((b) => b.getAttribute('aria-selected'))).toEqual([
      'true',
      'false',
      'false',
      'false',
    ]);
    expect(buttons.map((b) => b.tabIndex)).toEqual([0, -1, -1, -1]);
    expect(panels.map((p) => p.hidden)).toEqual([false, true, true, true]);
    buttons.forEach((button, index) => {
      expect(button.getAttribute('aria-controls')).toBe(panels[index]?.id);
      expect(panels[index]?.getAttribute('aria-labelledby')).toBe(button.id);
    });
  });

  it('moves with the arrows, wraps around, and Home and End jump to the ends', () => {
    const { buttons, panels } = mount();

    press(buttons[0] as HTMLElement, 'ArrowRight');
    expect(buttons[1]?.getAttribute('aria-selected')).toBe('true');
    expect(panels[1]?.hidden).toBe(false);
    press(buttons[1] as HTMLElement, 'ArrowLeft');
    press(buttons[0] as HTMLElement, 'ArrowLeft');
    expect(buttons[3]?.getAttribute('aria-selected')).toBe('true');
    press(buttons[3] as HTMLElement, 'Home');
    expect(buttons[0]?.getAttribute('aria-selected')).toBe('true');
    press(buttons[0] as HTMLElement, 'End');
    expect(buttons[3]?.getAttribute('aria-selected')).toBe('true');
  });

  it('leaves the other keys alone', () => {
    const { buttons } = mount();
    const event = new KeyboardEvent('keydown', { key: 'a', bubbles: true, cancelable: true });
    buttons[0]?.dispatchEvent(event);
    expect(event.defaultPrevented).toBe(false);
    expect(buttons[0]?.getAttribute('aria-selected')).toBe('true');
  });

  it('shows the statement as paragraphs and the tables with their row note', () => {
    const { panels } = mount();

    expect(panels[0]?.querySelectorAll('p')).toHaveLength(3);
    expect(panels[1]?.textContent).toContain('Se muestran 1 de 40 filas.');
    expect(panels[1]?.querySelector('abbr')?.textContent).toBe('PK');
  });

  it('copies the schema, and says so when the clipboard refuses', async () => {
    const { panels } = mount();
    const writeText = vi
      .fn()
      .mockResolvedValueOnce(undefined)
      .mockRejectedValueOnce(new Error('no'));
    Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true });
    const [schema, seed] = [...(panels[3]?.querySelectorAll('button') ?? [])];

    schema?.click();
    await Promise.resolve();
    await Promise.resolve();
    expect(writeText).toHaveBeenCalledWith('CREATE TABLE t (a INT)');
    expect(schema?.textContent).toBe('Copiado');

    seed?.click();
    await Promise.resolve();
    await Promise.resolve();
    expect(seed?.textContent).toBe('No se pudo copiar');
  });
});
