# macOS MicroVM Launcher (`launcher/macos`)

This directory contains the macOS launcher implementation for the TPI Practical Challenge Desktop client microVM migration (Milestone 3 / Task E2c).

## Overview

The macOS launcher implements the `GuestVmPort` contract defined in `packages/core/src/ports/guest-vm.ts`. It provides an isolated, hardware-accelerated Linux microVM execution environment on macOS hosts, adhering to the non-negotiable security rule:

> **THE STUDENT MUST NOT CONTROL THE ENVIRONMENT, ONLY USE IT TO DO THE ACTIVITIES.**

In accordance with this principle:
- The microVM guest contains **no network interface cards (NICs)**.
- No host directories are mounted (no virtio-fs or 9p shares).
- All communication between the host main process and the guest occurs exclusively through a single multiplexed channel (vsock or virtio-serial) over local UNIX domain sockets.
- No TCP control endpoints (e.g. QMP/REST/gRPC over TCP) are exposed or permitted.

## Supported Engines

The launcher supports two engine backends:
1. **Apple Virtualization.framework (`virtualization-framework`, default)**: Apple's native hypervisor framework introduced in macOS 11 and significantly enhanced in macOS 13 (Ventura), macOS 14 (Sonoma), and macOS 15 (Sequoia).
2. **libkrun (`libkrun`)**: An alternative lightweight virtualization engine utilizing Hypervisor.framework.

See [`ARCHITECTURE.md`](./ARCHITECTURE.md) for detailed analysis and engine selection rationale.

## Hardware & System Requirements

Fail-closed preflight checks enforce the following minimum requirements before any VM process is launched:
- **Operating System:** macOS 13.0+ (Ventura, Darwin kernel >= 22.0.0), Apple Silicon (`arm64`) or Intel (`x64`).
- **Hardware Virtualization:** `kern.hv_support == 1` (verified via `sysctl`).
- **Memory (RAM):**
  - Minimum total system memory: 4 GiB (4096 MiB).
  - Minimum free/available memory: 1.5 GiB (1536 MiB).
- **CPU:** Minimum 2 physical/logical cores.

If any check fails, the launcher aborts immediately (`MacosPreflightError`) without spawning any VM process.

## Architecture & Components

- `src/preflight.ts`: Hardware and OS capability verification (`runMacosPreflight`, `assertPreflightOk`, `MacosPreflightError`).
- `src/engine-config.ts`: Configuration generator and strict security validator that rejects network flags (`-netdev`, `-nic`, `virtio-net`, `tap`, `vmnet`), TCP control ports, and host folder mounts.
- `src/channel.ts`: `MacosGuestVmChannel` implementing `GuestVmChannel` with framed, newline-delimited JSON messaging, 512 KiB frame limit, and fail-closed termination on unknown stream names.
- `src/engine.ts`: Engine abstraction (`MacosVmEngine`, `VirtualizationFrameworkEngine`, `LibkrunEngine`).
- `src/macos-launcher.ts`: Core lifecycle orchestrator implementing `GuestVmPort` (`start`, `stop`, `health`, `channel`).
- `src/types.ts`: Interface and configuration type definitions.

## Testing & Verification

Unit tests are located in `tests/` and can be run via Vitest:

```sh
node node_modules/vitest/dist/cli.js run --config launcher/macos/vitest.config.ts --coverage
```

Linting and typechecking:
```sh
node node_modules/eslint/bin/eslint.js launcher/macos/
node node_modules/typescript/lib/tsc.js -p launcher/macos/tsconfig.json --noEmit
```
