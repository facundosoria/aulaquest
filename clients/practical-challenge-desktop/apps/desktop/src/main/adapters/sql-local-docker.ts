import { spawn } from 'node:child_process';
import type { StreamResult } from './sql-environment';
import type { DockerResult } from './sql-local-runner';

/** Tope de lo que se lee del proceso: una salida descontrolada no se acumula en memoria. */
const MAX_OUTPUT_BYTES = 4 * 1024 * 1024;

/**
 * `docker <args>` sin shell, con stdin opcional y un plazo. Nada del script del alumno pasa por los argumentos: va por
 * stdin, así no aparece en la lista de procesos ni en los logs del cliente.
 */
export function runDocker(
  args: readonly string[],
  stdin?: string,
  timeoutMs = 60_000,
): Promise<DockerResult> {
  return new Promise((resolve) => {
    let stdout = '';
    let stderr = '';
    let settled = false;
    const finish = (result: DockerResult): void => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      resolve(result);
    };
    const child = spawn('docker', [...args], {
      stdio: ['pipe', 'pipe', 'pipe'],
      windowsHide: true,
    });
    const timer = setTimeout(() => {
      child.kill('SIGKILL');
      finish({ code: null, stdout, stderr: `${stderr}\n[timeout]` });
    }, timeoutMs);
    child.stdout.setEncoding('utf8');
    child.stderr.setEncoding('utf8');
    child.stdout.on('data', (chunk: string) => {
      if (stdout.length + chunk.length <= MAX_OUTPUT_BYTES) stdout += chunk;
    });
    child.stderr.on('data', (chunk: string) => {
      if (stderr.length < 8_192) stderr += chunk;
    });
    child.once('error', (error: NodeJS.ErrnoException) => {
      finish({ code: null, stdout, stderr: error.message, notFound: error.code === 'ENOENT' });
    });
    child.once('close', (code) => {
      finish({ code, stdout, stderr });
    });
    child.stdin.on('error', () => undefined);
    if (stdin !== undefined) child.stdin.write(stdin);
    child.stdin.end();
  });
}

/**
 * `docker <args>` que entrega la salida línea por línea (el progreso de `pull` va por stdout y el de `build` por
 * stderr) y se corta con la señal: cancelar mata el proceso `docker`, que deja de bajar capas.
 */
export function streamDocker(
  args: readonly string[],
  onLine: (line: string) => void,
  signal: AbortSignal,
): Promise<StreamResult> {
  return new Promise((resolve) => {
    let tail = '';
    let settled = false;
    const finish = (result: StreamResult): void => {
      if (settled) return;
      settled = true;
      signal.removeEventListener('abort', abort);
      resolve(result);
    };
    const child = spawn('docker', [...args], {
      stdio: ['ignore', 'pipe', 'pipe'],
      windowsHide: true,
    });
    const abort = (): void => {
      child.kill('SIGKILL');
      finish({ code: null, stderrTail: tail, aborted: true });
    };
    if (signal.aborted) {
      abort();
      return;
    }
    signal.addEventListener('abort', abort, { once: true });
    const lines = (chunk: string, remember: boolean): void => {
      if (remember) tail = `${tail}${chunk}`.slice(-2_048);
      chunk.split(/\r?\n|\r/).forEach((line) => {
        if (line.trim() !== '') onLine(line);
      });
    };
    child.stdout.setEncoding('utf8');
    child.stderr.setEncoding('utf8');
    child.stdout.on('data', (chunk: string) => {
      lines(chunk, false);
    });
    child.stderr.on('data', (chunk: string) => {
      lines(chunk, true);
    });
    child.once('error', (error: NodeJS.ErrnoException) => {
      finish({ code: null, stderrTail: error.message, notFound: error.code === 'ENOENT' });
    });
    child.once('close', (code) => {
      finish({ code, stderrTail: tail });
    });
  });
}
