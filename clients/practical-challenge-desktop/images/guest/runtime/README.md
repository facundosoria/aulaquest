# Unprivileged OCI Stack Image Runner (microVM Runtime)

This directory implements the unprivileged OCI stack image runner for the microVM guest environment, fulfilling **RUN-016** and Working Assumption **S1** (`docs/microvm/assumptions/working-assumptions.md`).

## Architectural Invariants

1. **Digest Pinning & Tamper Enforcement (RUN-016):**
   - Toolchains and services are pinned by immutable cryptographic digest (`<repository>@sha256:<64 hex>`).
   - Image layers and rootfs digests are verified prior to execution; any tampered content fails closed immediately with `IMAGE_DIGEST_MISMATCH`.
2. **Guest Isolation (No-NIC & No Host Mounts):**
   - In accordance with the non-negotiable security rule in `AGENTS.md`, the guest VM contains no network interface controller (no NIC).
   - The runtime denies all network syscalls (Landlock TCP rules are strictly disabled).
   - No host mounts exist: attempts to reference host paths (e.g. `/host`, `docker.sock`, `/dev/kmem`) are rejected with `FORBIDDEN_PATH_ACCESS`.
3. **Least Privilege & Landlock Sandboxing:**
   - Subprocesses execute as an unprivileged user (UID/GID 1000/1001), never as root (UID 0).
   - Toolchain layers and guest root binaries are mounted read-only.
   - Only the session attempt workspace and an ephemeral scratch tmpdir are writable.
   - Environment variables are scrubbed against secret keywords (CON-400).
4. **cgroups v2 Resource Bounding:**
   - Memory is bounded via `memory.max` (with `memory.high` set to 90% for throttling before OOM kill).
   - CPU is bounded via `cpu.max` (quota and period computed from stack `cpus`).
   - PIDs are constrained via `pids.max`.
   - Execution time is bounded by `timeoutSec` (exits with code 124 on expiration).
5. **Runtime Abstraction (`crun` / Safe Double):**
   - When native Linux kernel namespaces, cgroups v2, and `crun` are available, an OCI bundle specification is executed unprivileged.
   - On development environments, tests, or non-Linux host platforms (e.g. macOS), the runtime activates the `ChrootDoubleRuntime` safe double, which enforces identical verification, policy checks, resource limits, and timeout isolation while declaring unavailable host verification.
