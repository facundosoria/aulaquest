/**
 * How much memory the Docker VM must have (decisions D1 and D3 of the dynamic WSL memory plan). The
 * launch script (Practical `run.ps1`) sizes the WSL 2 VM from the computer's RAM (a ceiling of
 * `min(6 GB, RAM - 2 GB)`, the VM only takes what it uses); the app does not know the computer's RAM,
 * so it only checks the floor and the recommendation (`engine-memory`):
 *
 * - below `MIN_ENGINE_MEMORY_BYTES` the app cannot start the assessment: the check fails;
 * - below `RECOMMENDED_ENGINE_MEMORY_BYTES` it works but can be slow: the check warns;
 * - from it on the check passes.
 *
 * Both are configured sizes: the check compares `MemTotal` against them times
 * `ENGINE_MEMORY_REPORTING_MARGIN` (the kernel keeps part of the memory a VM gets).
 *
 * Kept in a module of its own (no import from `requirements.ts`) so the requirement thresholds and the
 * container checks read the same numbers without a cycle.
 */
export const MIN_ENGINE_MEMORY_BYTES = 2 * 1024 ** 3;
export const RECOMMENDED_ENGINE_MEMORY_BYTES = 4 * 1024 ** 3;
