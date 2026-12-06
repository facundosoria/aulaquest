/**
 * Decide si el IDE de este intento arranca en el modo guiado (el wizard del robot). El disparador es el campo
 * `ide_tutorial` del intercambio, que solo trae el desafío tutorial. Para probarlo sin backend hay un interruptor
 * de desarrollo (`TPI_DEV_IDE_TUTORIAL=1`) que fuerza el modo en cualquier intento; en producción se ignora.
 */

/** Variable de entorno del interruptor de desarrollo. */
export const DEV_IDE_TUTORIAL_ENV = 'TPI_DEV_IDE_TUTORIAL';

export interface IdeTutorialSources {
  /** La sesión emparejada: de ella sale `ideTutorial`. */
  readonly session: {
    pairedSession(): Promise<{ readonly ideTutorial?: boolean | undefined } | undefined>;
  };
  /** El entorno del proceso principal (solo se lee el interruptor de desarrollo). */
  readonly env: Readonly<Record<string, string | undefined>>;
  /** `production` ignora el interruptor de desarrollo. */
  readonly nodeEnv: string;
}

/** Si el interruptor de desarrollo está prendido y se permite en este entorno. */
export function devIdeTutorialOn(
  env: Readonly<Record<string, string | undefined>>,
  nodeEnv: string,
): boolean {
  return nodeEnv !== 'production' && env[DEV_IDE_TUTORIAL_ENV] === '1';
}

/**
 * El resolvedor que lee el proveedor del IDE cada vez que crea un contenedor. Una lectura que falla da `false`:
 * el tutorial es un extra, nunca un motivo para que el IDE no arranque.
 */
export function createIdeTutorialResolver(sources: IdeTutorialSources): () => Promise<boolean> {
  return async () => {
    if (devIdeTutorialOn(sources.env, sources.nodeEnv)) return true;
    try {
      return (await sources.session.pairedSession())?.ideTutorial === true;
    } catch {
      return false;
    }
  };
}
