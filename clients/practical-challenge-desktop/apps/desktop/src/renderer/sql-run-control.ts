/**
 * El ciclo de una prueba SQL y de su cancelación, sin DOM. Reglas:
 * - nunca hay dos pruebas superpuestas;
 * - tras Detener, no se inicia otra hasta que la cancelación se confirme;
 * - si la cancelación FALLA, la prueba original sigue siendo la activa: cuando termina (bien o mal) la
 *   pantalla se libera, y mientras tanto se puede volver a pedir Detener. Nunca queda trabada.
 */
export interface RunControlCallbacks<R> {
  readonly run: (sql: string) => Promise<R>;
  readonly cancel: () => Promise<void>;
  /** El resultado de la prueba activa (una prueba cancelada y confirmada no llama a esto). */
  readonly onResult: (result: R) => void;
  readonly onFailure: (error: unknown) => void;
  readonly onCancel: (outcome: 'confirmed' | 'failed') => void;
  /** Cambió `running` o `cancelling`: la pantalla vuelve a calcular qué botones se habilitan. */
  readonly onChange: () => void;
}

export interface RunControl {
  /** Hay una prueba activa (iniciada y sin terminar ni cancelar). */
  readonly running: () => boolean;
  /** Hay un pedido de cancelación en vuelo. */
  readonly cancelling: () => boolean;
  /** Inicia una prueba; `false` si no se puede (ya hay una, o se está cancelando). */
  readonly start: (sql: string) => boolean;
  /** Pide detener la prueba activa; `false` si no hay nada que detener o ya se está cancelando. */
  readonly stop: () => boolean;
}

export function createRunControl<R>(callbacks: RunControlCallbacks<R>): RunControl {
  let sequence = 0;
  let active: number | undefined;
  let cancelling = false;

  const settle = (mine: number, deliver: () => void): void => {
    // Una prueba cancelada y confirmada ya no es la activa: su resultado se descarta.
    if (active !== mine) return;
    active = undefined;
    deliver();
    callbacks.onChange();
  };

  return {
    running: () => active !== undefined,
    cancelling: () => cancelling,

    start(sql) {
      if (active !== undefined || cancelling) return false;
      const mine = ++sequence;
      active = mine;
      callbacks.onChange();
      void callbacks.run(sql).then(
        (result) => {
          settle(mine, () => {
            callbacks.onResult(result);
          });
        },
        (error: unknown) => {
          settle(mine, () => {
            callbacks.onFailure(error);
          });
        },
      );
      return true;
    },

    stop() {
      const target = active;
      if (target === undefined || cancelling) return false;
      cancelling = true;
      callbacks.onChange();
      void callbacks.cancel().then(
        () => {
          cancelling = false;
          // Confirmada: la prueba queda abandonada y se puede iniciar otra.
          if (active === target) active = undefined;
          callbacks.onCancel('confirmed');
          callbacks.onChange();
        },
        () => {
          cancelling = false;
          // Fallida: la prueba original sigue activa; se libera cuando termine, o con otro Detener.
          callbacks.onCancel('failed');
          callbacks.onChange();
        },
      );
      return true;
    },
  };
}
