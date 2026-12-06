import type { EnvDegradedComponent } from '../ports/app-event-sink';
import type { ComponentPhase, SupervisedComponent } from './policy';
import { m } from '../messages/index';

/**
 * What `ENV_DEGRADED` (CON-111) says about a supervised component. The contract has four components:
 * the editor, its gateway and the IDE container are all `IDE`; the IDE proxy is the IDE's only way
 * to the platform and is reported as `SERVICE`; the toolchain proxy is `TOOLCHAIN`. The reason is a
 * short machine-readable code, never a message.
 */
export function envDegradedFor(component: SupervisedComponent): {
  readonly component: EnvDegradedComponent;
  readonly reason: string;
} {
  switch (component) {
    case 'engine':
      return { component: 'DOCKER', reason: 'daemon-unavailable' };
    case 'ide':
      return { component: 'IDE', reason: 'ide-exited' };
    case 'editor':
      return { component: 'IDE', reason: 'editor-unresponsive' };
    case 'editor-gateway':
      return { component: 'IDE', reason: 'editor-gateway-down' };
    case 'ide-proxy':
      return { component: 'SERVICE', reason: 'ide-proxy-down' };
    case 'toolchain-proxy':
      return { component: 'TOOLCHAIN', reason: 'toolchain-proxy-down' };
  }
}

export interface SupervisionText {
  readonly title: string;
  readonly detail: string;
}

const SAFE = (): string => m('supervisionMessages.tus-archivos-estan-a-salvo');
const MANUAL = (): string => m('supervisionMessages.usa-reiniciar-el-entorno-para');

const SUBJECT: Readonly<Record<Exclude<SupervisedComponent, 'engine'>, string>> = {
  get ide() {
    return m('supervisionMessages.el-entorno-del-editor');
  },
  get editor() {
    return m('supervisionMessages.el-editor');
  },
  get 'editor-gateway'() {
    return m('supervisionMessages.la-puerta-del-editor');
  },
  get 'ide-proxy'() {
    return m('supervisionMessages.el-proxy-de-red-del');
  },
  get 'toolchain-proxy'() {
    return m('supervisionMessages.el-proxy-de-red-de');
  },
};

/** One readable sentence pair per component and phase. Only these texts reach the screen. */
export function describeSupervision(
  component: SupervisedComponent,
  phase: Exclude<ComponentPhase, 'healthy'>,
  runtime: 'docker' | 'vm' = 'docker',
): SupervisionText {
  if (component === 'engine') {
    if (runtime === 'vm') {
      return phase === 'failed'
        ? { title: 'El entorno no responde', detail: `${SAFE()} ${MANUAL()}` }
        : { title: 'El entorno se detuvo', detail: `${SAFE()} Lo estamos reiniciando.` };
    }
    return phase === 'failed'
      ? {
          title: m('supervisionMessages.docker-no-responde'),
          detail: `${SAFE()} ${MANUAL()}`,
        }
      : {
          title: m('supervisionMessages.docker-se-detuvo'),
          detail: m('supervisionMessages.safe-inicia-docker-el-entorno', { safe: SAFE() }),
        };
  }
  const subject = SUBJECT[component];
  switch (phase) {
    case 'degraded':
    case 'recovering':
      return {
        title: m('supervisionMessages.subject-se-detuvo', { subject }),
        detail: m('supervisionMessages.safe-lo-estamos-iniciando-de-nuevo', { safe: SAFE() }),
      };
    case 'failed':
      return {
        title: m('supervisionMessages.subject-sigue-deteniendose', { subject: subject }),
        detail: m('supervisionMessages.safe-pausamos-los-reinicios-automaticos', {
          safe: SAFE(),
          manual: MANUAL(),
        }),
      };
  }
}
