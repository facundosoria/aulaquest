# Eclipse JDT Language Server (JDT LS) Packaging & Launcher

This directory packages and coordinates the Eclipse JDT Language Server (`jdtls`) inside the microVM guest,.

## Dynamic JRE Resolution from Stack

In the previous Docker container architecture, the base image had a fixed Java version (e.g. JDK 17). In the microVM architecture under Working Assumption **S1**:

1. **Stack-Supplied JRE:**
   The Java runtime is **supplied dynamically by the stack toolchain image** (for example, `maven:3.9-eclipse-temurin-21` provides Temurin JDK 21). The guest base image does not fix a static Java version for challenge projects.
2. **Automatic Discovery & Inspection:**
   `jre-resolver.mjs` inspects the mounted stack toolchain image for standard JDK layouts (`opt/java/openjdk`, `usr/lib/jvm/*`, etc.), parses the JDK `release` file, verifies the Java major version, and ensures compatibility with JDT LS (Java >= 17).
3. **Compiler Compliance Synchronization:**
   `jdt-config.mjs` automatically configures Eclipse JDT compiler compliance, source version, and target platform properties (`-Dorg.eclipse.jdt.core.compiler.compliance=<majorVersion>`) to match the stack's JDK (e.g. Java 21).
4. **Frozen Protocol LSP Filter:**
   In compliance with `docs/microvm/contracts/README.md` (§2.2, Table `lsp`), `lsp-relay.mjs` enforces the restricted allowlist of LSP methods (`initialize`, `textDocument/completion`, `hover`, `definition`, `formatting`, `publishDiagnostics`) and sanitizes markdown hover content against HTML/script injections.
