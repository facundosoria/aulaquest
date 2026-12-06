import { afterEach, describe, expect, it, vi } from 'vitest';
import { demoBuildLabel, demoBuildText, isDemoBuildBundle, windowTitle } from './demo-label';

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('demo build label', () => {
  it('shows a visible label only for a demo build', () => {
    expect(demoBuildLabel(true)).toBe(demoBuildText());
    expect(demoBuildLabel(false)).toBeUndefined();
  });

  it('says what the demo build is and is not for', () => {
    expect(demoBuildText()).toMatch(/^DEMO/);
    expect(demoBuildText()).toMatch(/no sirve para evaluaciones reales/i);
    expect(demoBuildText()).toMatch(/de prueba/i);
  });

  it('puts the label in the window title too', () => {
    expect(windowTitle(true)).toBe('TPI Assessment (DEMO)');
    expect(windowTitle(false)).toBe('TPI Assessment');
  });

  it('reads the build constant and fails closed when it is not defined', () => {
    expect(isDemoBuildBundle()).toBe(false);
    vi.stubGlobal('__TPI_DEMO_BUILD__', true);
    expect(isDemoBuildBundle()).toBe(true);
    vi.stubGlobal('__TPI_DEMO_BUILD__', 'true');
    expect(isDemoBuildBundle()).toBe(false);
  });
});
