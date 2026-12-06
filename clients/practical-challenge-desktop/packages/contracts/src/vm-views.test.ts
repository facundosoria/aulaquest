import { describe, expect, it } from 'vitest';
import {
  sha256DigestSchema,
  vmDataRemovalInventoryViewSchema,
  vmDiagnosticsViewSchema,
  vmEnvironmentReportPayloadSchema,
  vmGuestImageViewSchema,
  vmHypervisorTypeSchema,
  vmIdeHandleSchema,
  vmRequirementCheckSchema,
  vmRequirementsReportViewSchema,
  vmSystemReportSchema,
  vmWorkspaceDiskViewSchema,
} from './vm-views';

describe('sha256DigestSchema', () => {
  it('accepts valid lowercase 64-hex SHA-256 digest', () => {
    const valid = 'sha256:7f83b1657ff1fc53b92dc18148a1d65dfc2d4b1fa3d677284addd200126d9069';
    expect(sha256DigestSchema.safeParse(valid).success).toBe(true);
  });

  it('rejects uppercase or invalid length digests', () => {
    expect(
      sha256DigestSchema.safeParse(
        'sha256:7F83B1657FF1FC53B92DC18148A1D65DFC2D4B1FA3D677284ADDD200126D9069',
      ).success,
    ).toBe(false);
    expect(sha256DigestSchema.safeParse('sha256:short').success).toBe(false);
    expect(sha256DigestSchema.safeParse('md5:7f83b1657ff1fc53b92dc18148a1d65d').success).toBe(
      false,
    );
  });
});

describe('vmDataRemovalInventoryViewSchema', () => {
  it('validates inventory view with workspace disks and guest images instead of docker containers/volumes', () => {
    const inventory = {
      sessionActive: false,
      vmAvailable: true,
      appData: ['/var/log/tpi', '/tmp/tpi-cache'],
      pendingEvidence: 0,
      workspaceDisks: [
        {
          name: 'tpi-ws-disk-97a9',
          keySuffix: '97a9',
          sizeBytes: 104857600,
          encrypted: false,
        },
      ],
      guestImages: [
        {
          ref: 'ghcr.io/utn-tpi/guest-rootfs:v1',
          digest: 'sha256:7f83b1657ff1fc53b92dc18148a1d65dfc2d4b1fa3d677284addd200126d9069',
          present: true,
          sizeBytes: 524288000,
        },
      ],
      warning: null,
      notes: ['Disks can be safely deleted.'],
    };
    expect(vmDataRemovalInventoryViewSchema.safeParse(inventory).success).toBe(true);
    expect(vmWorkspaceDiskViewSchema.safeParse(inventory.workspaceDisks[0]).success).toBe(true);
    expect(vmGuestImageViewSchema.safeParse(inventory.guestImages[0]).success).toBe(true);
  });
});

describe('vmRequirementsReportViewSchema & preflight checks', () => {
  it('validates VM requirements report with hypervisor and engine details', () => {
    const system = {
      os: 'linux-x64',
      vmEngine: 'qemu-kvm',
      vmEngineVersion: '9.0.0',
      hypervisorAvailable: true,
      hypervisorType: 'kvm' as const,
      totalRamBytes: 17179869184,
      freeDiskBytes: 53687091200,
    };
    expect(vmSystemReportSchema.safeParse(system).success).toBe(true);
    expect(vmHypervisorTypeSchema.safeParse('kvm').success).toBe(true);
    expect(vmHypervisorTypeSchema.safeParse('whpx').success).toBe(true);
    expect(vmHypervisorTypeSchema.safeParse('hvf').success).toBe(true);

    const report = {
      checks: [
        {
          id: 'check-kvm',
          title: 'Hardware Acceleration (/dev/kvm)',
          status: 'pass' as const,
        },
        {
          id: 'check-network-isolation',
          title: 'Guest Network Interface Absence',
          status: 'pass' as const,
        },
      ],
      passed: true,
      system,
    };
    expect(vmRequirementsReportViewSchema.safeParse(report).success).toBe(true);
    expect(vmRequirementCheckSchema.safeParse(report.checks[0]).success).toBe(true);
  });
});

describe('vmIdeHandleSchema', () => {
  it('validates VM handle without code-server url/port/secret', () => {
    const handle = {
      sessionId: 'd9428888-122b-4a3b-8b5a-55b1e3f6a102',
      vmId: 'vm-inst-01',
      runtime: 'vm' as const,
      guestState: 'ready' as const,
      channelReady: true,
    };
    expect(vmIdeHandleSchema.safeParse(handle).success).toBe(true);
  });
});

describe('vmDiagnosticsViewSchema', () => {
  it('validates diagnostics view containing VM engine and guest logs', () => {
    const diag = {
      vmEngine: 'qemu-kvm',
      vmEngineVersion: '9.0.0',
      guestImageDigest: 'sha256:7f83b1657ff1fc53b92dc18148a1d65dfc2d4b1fa3d677284addd200126d9069',
      guestUptimeMs: 3600000,
      channelHealth: 'healthy' as const,
      launcherLogs: ['[qemu] starting microvm...', '[qemu] accelerator=kvm active'],
      guestLogs: ['[init] mounted rootfs ro verity', '[tpi-agent] ready on vsock port 1024'],
    };
    expect(vmDiagnosticsViewSchema.safeParse(diag).success).toBe(true);
  });
});

describe('vmEnvironmentReportPayloadSchema (DSK-041)', () => {
  it('validates ENV_REPORTED payload in VM mode preserving all 6 fields', () => {
    const envReport = {
      appVersion: '0.1.0-beta.1',
      os: 'linux-x64',
      dockerVersion: 'qemu-9.0.0 (microvm-kvm)', // carries VM engine version
      ideImageDigest: 'sha256:7f83b1657ff1fc53b92dc18148a1d65dfc2d4b1fa3d677284addd200126d9069', // carries guest image digest
      toolchainImageDigests: [
        'sha256:7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5',
      ], // from stack
      stackHash: 'sha256:fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210',
    };
    expect(vmEnvironmentReportPayloadSchema.safeParse(envReport).success).toBe(true);
  });
});
