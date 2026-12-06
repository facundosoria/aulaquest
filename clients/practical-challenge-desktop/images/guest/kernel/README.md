# MicroVM Pinned Kernel Definition (`images/guest/kernel/`)

This directory defines the reproducible, pinned Linux kernel configuration for the TPI Practical Challenge desktop microVM guest.

## 1. Pinned Kernel Specification

- **Upstream Version:** Linux `6.6.78` LTS
- **Upstream Source:** `https://cdn.kernel.org/pub/linux/kernel/v6.x/linux-6.6.78.tar.xz`
- **Source SHA-256:** `5aa39a9bd555133ad741058f9908a277e6b36bb928481e747d885b50aaaa93ed`
- **Compiler Target:** GCC 13+ or Clang 17+ with reproducible environment variables (`KBUILD_BUILD_USER`, `KBUILD_BUILD_HOST`, `SOURCE_DATE_EPOCH`).
- **Configuration Targets:**
  - `microvm-x86_64.config`: Pinned configuration for x86_64 microVMs (KVM / WHPX / QEMU).
  - `microvm-aarch64.config`: Pinned configuration for aarch64 microVMs (Apple Silicon / ARM64).

## 2. Security Invariants (Fail-Closed)

### A. Strict No-NIC Policy
Per `AGENTS.md`, security is non-negotiable and the student must never control the environment. The guest microVM has **no network interface controller (no NIC)**:
- All external network device drivers are completely compiled out (`# CONFIG_NETDEVICES is not set`, `# CONFIG_ETHERNET is not set`, `# CONFIG_VIRTIO_NET is not set`, `# CONFIG_TUN is not set`, `# CONFIG_WLAN is not set`). Linux 6.6.78 builds the loopback driver from `drivers/net/Makefile` under `CONFIG_NET`, so `CONFIG_NETDEVICES` is not needed.
- `CONFIG_INET=y` supplies IPv4/TCP sockets for the guest egress relay at `127.0.0.1:3128`. It does not add an external interface; IPv6 and netfilter stay disabled, and init forces `net.ipv4.ip_forward=0`.
- Init raises only `lo` with `ip link set lo up`; `iproute2` is included in the rootfs for this operation.
- The sole communication channel between host and guest is the point-to-point **VirtIO VSOCK** (`CONFIG_VSOCKETS=y`, `CONFIG_VIRTIO_VSOCKETS=y`) or VirtIO console/serial (`CONFIG_VIRTIO_CONSOLE=y`).
- Any attempt to add a network device to the guest fails at the kernel hardware driver level. After changing these configs, rebuild the guest with `BUILD_MODE=real images/guest/build/build.sh <aarch64|x86_64>`; the corresponding kernel `Image` hash changes, as do `rootfs.squashfs` (init and iproute2) and derived signed guest-image artifacts.

### B. Read-Only Root Filesystem with dm-verity
- `CONFIG_MD=y`, `CONFIG_BLK_DEV_DM=y`, `CONFIG_DM_VERITY=y` are enabled as built-ins.
- The guest kernel boots with rootfs verified against a cryptographic Merkle tree (SHA-256). Any modification or bit flip in rootfs blocks immediately triggers an I/O error / kernel panic (fail-closed).
- Ephemeral writable space (e.g. `/tmp`, `/run`) uses `tmpfs` or `CONFIG_OVERLAY_FS=y` with an ephemeral upper layer, ensuring the base system remains strictly read-only and immutable.

### C. Process Sandboxing & Isolation
- `CONFIG_SECURITY_LANDLOCK=y`: Restricts filesystem and socket actions for unprivileged student code execution.
- `CONFIG_SECCOMP=y` and `CONFIG_SECCOMP_FILTER=y`: Enforces syscall filtering on runner execution.
- `CONFIG_NAMESPACES=y` and `CONFIG_CGROUPS=y`: Strict CPU, memory, and PID limits on student processes.

## 3. Kernel Configuration Validation

The `check-kconfig.mjs` script automatically verifies compliance against the security specification:

```sh
node images/guest/kernel/check-kconfig.mjs images/guest/kernel/microvm-x86_64.config
node images/guest/kernel/check-kconfig.mjs images/guest/kernel/microvm-aarch64.config
```

If any forbidden networking option is enabled or any required security option is missing, validation fails closed with exit code 1.

## 4. macOS Kernel Build/Boot Notice: Unverifiable in Local Darwin Environment

> [!WARNING]
> **macOS Kernel Compilation and Direct Boot is Unverifiable Locally**
>
> 1. **Compilation Limitation:** The macOS host environment (Darwin kernel) lacks native Linux kernel build tools (`make` targeting Linux ELF, Linux Kconfig tools, Linux headers, and ELF cross-compilers). Building the Linux `vmlinuz` binary requires a Linux container or a dedicated Linux build environment.
> 2. **Boot Limitation:** macOS does not provide KVM (`/dev/kvm`). While macOS supports `Virtualization.framework` / `Hypervisor.framework`, booting a Linux microVM requires a compiled Linux kernel binary and initramfs image.
> 3. **Verification Strategy:** In local macOS development, the build pipeline runs in **dry-run mode**, which deterministically validates all configuration invariants, generates reproducible rootfs definitions, computes dm-verity Merkle trees, and signs/verifies Ed25519 manifests. Real kernel compilation and KVM boot execution are verified in Linux CI runners and Linux development environments.
