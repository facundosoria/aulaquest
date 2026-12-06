// Entry point of the try-it kit's printer (bundled by the kit into out/try/print-run-command.mjs).
import { printRunCommand } from './try-run-command';

const result = printRunCommand(process.argv.slice(2));
process.stdout.write(result.stdout);
process.stderr.write(result.stderr);
process.exitCode = result.exitCode;
