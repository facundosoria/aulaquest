import { describe, expect, it } from 'vitest';
import { SUPERVISED_COMPONENTS } from './policy';
import { describeSupervision, envDegradedFor } from './messages';

describe('envDegradedFor (CON-111 component and a machine-readable reason)', () => {
  it('maps every supervised component to a component of the contract', () => {
    expect(envDegradedFor('engine')).toEqual({ component: 'DOCKER', reason: 'daemon-unavailable' });
    expect(envDegradedFor('ide')).toEqual({ component: 'IDE', reason: 'ide-exited' });
    expect(envDegradedFor('editor')).toEqual({ component: 'IDE', reason: 'editor-unresponsive' });
    expect(envDegradedFor('editor-gateway')).toEqual({
      component: 'IDE',
      reason: 'editor-gateway-down',
    });
    expect(envDegradedFor('ide-proxy')).toEqual({ component: 'SERVICE', reason: 'ide-proxy-down' });
    expect(envDegradedFor('toolchain-proxy')).toEqual({
      component: 'TOOLCHAIN',
      reason: 'toolchain-proxy-down',
    });
  });

  it('only produces reasons made of lowercase words and dashes (never a message, a path or a URL)', () => {
    for (const component of SUPERVISED_COMPONENTS) {
      expect(envDegradedFor(component).reason).toMatch(/^[a-z]+(-[a-z]+)*$/);
    }
  });
});

describe('describeSupervision (student-facing text)', () => {
  it('tells the student their files are safe and what to do for every component and phase', () => {
    for (const component of SUPERVISED_COMPONENTS) {
      for (const phase of ['degraded', 'recovering', 'failed'] as const) {
        const text = describeSupervision(component, phase);
        expect(text.title.length).toBeGreaterThan(5);
        expect(text.detail).toMatch(/archivos están a salvo/i);
      }
    }
  });

  it('asks to start Docker while the engine is lost and does not promise a restart it cannot do', () => {
    const text = describeSupervision('engine', 'degraded');
    expect(text.title).toBe('Docker se detuvo');
    expect(text.detail).toMatch(/Iniciá Docker/);
    expect(text.detail).toMatch(/vuelve solo/);
  });

  it('says it is starting the IDE again while recovering', () => {
    expect(describeSupervision('ide', 'recovering').detail).toMatch(/iniciando de nuevo/);
  });

  it('asks to restart the environment once the automatic attempts stopped', () => {
    for (const component of SUPERVISED_COMPONENTS) {
      expect(describeSupervision(component, 'failed').detail).toMatch(/Reiniciar el entorno/);
    }
  });

  it('never contains a path, a URL, a container name or raw engine output', () => {
    for (const component of SUPERVISED_COMPONENTS) {
      for (const phase of ['degraded', 'recovering', 'failed'] as const) {
        const { title, detail } = describeSupervision(component, phase);
        expect(`${title} ${detail}`).not.toMatch(/https?:|[\\/]|tpi-|sha256|\{/);
      }
    }
  });
});
