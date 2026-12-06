# macOS MicroVM Launcher Architecture

## 1. Engine Selection Rationale

The macOS microVM launcher evaluated two virtualization solutions: **Apple Virtualization.framework (VZ)** and **libkrun**.

### Comparison Matrix

| Evaluation Criterion            | Apple Virtualization.framework (`virtualization-framework`)                                                           | libkrun (`libkrun`)                                                                    |
| ------------------------------- | --------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------- |
| **OS Integration**              | Native macOS system framework (`Virtualization.framework`) on macOS 13+ (Ventura), 14 (Sonoma), 15 (Sequoia).         | Dynamic library built upon `Hypervisor.framework` (HVF).                               |
| **External Dependencies**       | None. Shipped by Apple with the OS; no third-party native `.dylib` bundling required.                                 | Requires bundling precompiled `libkrun.dylib` and C/Rust runtime libraries.            |
| **Architectural Support**       | First-class native support for both Apple Silicon (`arm64`) and Intel (`x86_64`).                                     | Available for `arm64` and `x86_64`, but cross-build pipelines are third-party managed. |
| **Communication Channel**       | First-class `VZVirtioSocketDeviceConfiguration` (vsock) and `VZVirtioConsoleDeviceConfiguration`.                     | vsock support via `krun_add_vsock_port` or serial socket.                              |
| **Network Isolation**           | Total: `VZVirtualMachineConfiguration.networkDevices` array is left empty. No NIC hardware is created in the guest.   | Explicit `--no-net` argument disables network device initialization.                   |
| **Filesystem Isolation**        | Total: `VZVirtualMachineConfiguration.directorySharingDevices` is empty. Host directory sharing is physically absent. | Configured without `krun_add_disk_fs` host mounts.                                     |
| **Code Signing & Entitlements** | Standard Apple entitlement: `com.apple.security.virtualization`.                                                      | Standard Apple entitlement: `com.apple.security.hypervisor`.                           |

### Decision: Apple Virtualization.framework as Primary Supported Engine

**Apple Virtualization.framework is selected as the primary supported engine** because:

1. It eliminates third-party binary distribution overhead and security auditing of external dynamic libraries.
2. It provides optimal hardware acceleration on Apple Silicon (`arm64`) with minimal CPU and memory footprints.
3. Native vsock support enables a low-latency, zero-network bidirectional communication channel with the guest.
4. Complete testable abstraction (`MacosVmEngine`) allows seamless switching or fallback to `libkrun` if needed.

---

## 2. Security Boundaries & Invariants

The macOS launcher enforces the following security boundaries:

```text
 HOST (macOS, Main Process)                           GUEST microVM (Linux)
 ┌───────────────────────────────────────────────┐     ┌───────────────────────────────┐
 │ MacosGuestVmLauncher                          │     │ Guest Linux Kernel (ro root)  │
 │   ├─ runMacosPreflight() (fail-closed)        │     │   ├─ Isolated student env     │
 │   ├─ generateMacosVmConfig() (NIC-free)       │     │   ├─ Telemetry agent          │
 │   │    ├─ networkDevices: [] (ENFORCED)       │     │   ├─ tpi-exec runner          │
 │   │    └─ sharedDirectories: [] (ENFORCED)    │     │   └─ JDT LS                   │
 │   ├─ MacosGuestVmChannel                      │     │                               │
 │   │    └─ UNIX domain socket vsock channel ◄──┼─────┼──► /dev/vsock (port 1024)     │
 │   └─ ProcessRunner (/usr/local/bin/tpi-vz)    │     │   (NO eth0, NO wlan0, NO tun) │
 └───────────────────────────────────────────────┘     └───────────────────────────────┘
```

### Invariants:

1. **NIC-Free Virtual Machine (DSK-036, DSK-039):**
   - The launcher configuration prohibits and rejects all network devices (`-net`, `-netdev`, `-nic`, `virtio-net`, `vmnet`, `tap`, `bridge`, `macvtap`).
   - The guest kernel command-line rejects IP or network interface initialization arguments (e.g. `ip=`, `net.ifnames=`).
   - The guest microVM has no external network access whatsoever.
2. **No Host Directory Mounts:**
   - No host folders are exposed to the VM. `virtio-fs`, `9p`, `--mount`, and directory sharing device configurations are strictly rejected.
   - The guest root filesystem is mounted read-only (`root=/dev/vda ro`).
   - Student workspace data is isolated on a dedicated per-attempt disk image (`workspaceDiskPath`).
3. **No TCP Control Endpoints:**
   - All management and protocol transport occurs via local UNIX domain sockets representing virtio-serial or vsock endpoints.
   - Any argument or path containing TCP addresses (`tcp:`, `localhost:`, `127.0.0.1:`, `0.0.0.0:`) is rejected fail-closed.
4. **Channel Protocol Limits:**
   - Framing: Newline-delimited JSON.
   - Max frame byte limit: 512 KiB (`MAX_VM_FRAME_BYTES` = 524,288).
   - Stream allowlist: `'control' | 'runner' | 'lsp' | 'fs' | 'git' | 'sys'`. Any unrecognized stream name causes immediate, fail-closed channel termination.

---

## 3. Fail-Closed Preflight Pipeline

Before any VM engine process is created, `runMacosPreflight()` inspects the host:

1. **Platform Validation:** Host OS must report `darwin`.
2. **Architecture Validation:** Supported architectures are `arm64` (Apple Silicon) and `x64` (Intel).
3. **OS Version Check:** Requires macOS 13+ (Ventura), corresponding to Darwin major version >= 22. Older releases lack stable vsock and serial Virtualization.framework features.
4. **Hypervisor Acceleration Check:** Executes `sysctl -n kern.hv_support` and verifies that the output is `1`.
5. **Memory Thresholds:**
   - Total RAM >= 4 GiB (4096 MiB).
   - Available/Free RAM >= 1.5 GiB (1536 MiB).
6. **CPU Cores:** Minimum 2 cores available.

If any check fails, `assertPreflightOk` throws a `MacosPreflightError` detailing all failures, preventing process execution.

---

## 4. Lifecycle State Machine

The launcher conforms to the `GuestVmPort` interface from `@tpi/core`:

```mermaid
stateDiagram-v2
  [*] --> Preflight
  Preflight --> Stopped: Preflight failed (MacosPreflightError)
  Preflight --> Starting: Preflight OK
  Starting --> Healthy: Process spawned, channel established
  Healthy --> Unhealthy: Process crashed / non-zero exit
  Healthy --> Stopped: stop() called (SIGTERM -> SIGKILL)
  Unhealthy --> Stopped: stop() called / cleanup
  Stopped --> [*]
```

- **`start(request)`:**
  1. Validates `sessionId` and parameters.
  2. Runs fail-closed preflight check.
  3. Generates and validates NIC-free, mount-free `MacosVmConfig`.
  4. Generates argument vector via `engine.buildArgv()`.
  5. Spawns VM runner process using `ProcessRunner`.
  6. Initializes `MacosGuestVmChannel`.
  7. Returns `GuestVmHandle` (`vmId`, `sessionId`, `engineVersion`).
- **`stop(vmId)`:**
  1. Sends graceful `sys.shutdown` frame over the channel.
  2. Sends `SIGTERM` to the VM runner process.
  3. Waits up to 800 ms for graceful exit; falls back to `SIGKILL` if still alive.
  4. Closes the communication channel.
  5. Removes temporary local domain socket files.
  6. Updates health status to `'stopped'`.
- **`health(vmId)`:** Returns `'healthy' | 'unhealthy' | 'stopped'`.
- **`channel(vmId)`:** Returns the active `GuestVmChannel` instance.
