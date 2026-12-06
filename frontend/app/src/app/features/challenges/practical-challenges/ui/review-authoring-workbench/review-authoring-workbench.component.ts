import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  Injector,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { EMPTY, Subject, catchError, debounceTime, finalize, switchMap } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericInput,
  GenericPageLoading,
  GenericSelect,
  type GenericSelectOption,
  GenericTabItem,
  GenericTabs,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { reloadAfterWrite } from '../../../../../core/http';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { ApiError, httpStatusOf } from '../../../../../core/models/problem-details.model';
import { generateUuidV4 } from '../../../../../core/utils/secure-random-uuid';
import { vpcrErrorKey } from '../../data-access/review-challenge-errors';
import { ReviewChallengeAuthoringService } from '../../data-access/review-challenge-authoring.service';
import {
  clearVpcrAuthoringDraft,
  readVpcrAuthoringDraft,
  saveVpcrAuthoringDraft,
  vpcrAuthoringDraftKey,
  VpcrAuthoringDraft,
} from '../../data-access/review-challenge-drafts.store';
import {
  DEFAULT_VPCR_LANGUAGE,
  VPCR_LANGUAGE_EXTENSIONS,
  VPCR_MAX_FILES,
  VPCR_PR_STATES,
  VPCR_SEVERITIES,
  VpcrDiffFile,
  VpcrExpectedFindingDraft,
  VpcrFileInput,
  VpcrLanguage,
  VpcrPrState,
  VpcrReviewChallengeAuthoringResponse,
  VpcrReviewChallengePreviewResponse,
  VpcrReviewChallengeRequest,
  VpcrSeverity,
  VpcrSide,
  isIncompleteVpcrFinding,
  isVpcrFileChanged,
  isVpcrLanguage,
  isVpcrPrState,
  isVpcrSeverity,
  vpcrFileProblems,
  vpcrReadyProblems,
} from '../../data-access/review-challenge.models';
import {
  VpcrDiffLinePick,
  VpcrDiffSelection,
  VpcrDiffViewerComponent,
} from '../../ui/vpcr-diff-viewer/vpcr-diff-viewer.component';
import { vpcrSeverityLabelKey, vpcrSeverityTone } from '../../ui/vpcr-severity';

type VpcrSampleFiles = readonly [VpcrFileInput, VpcrFileInput, VpcrFileInput];

/**
 * The conditions the backend reports in the preview, each with the key that tells the author
 * about it. A condition this screen does not know about falls back to a generic message.
 */
const PREVIEW_WARNING_KEYS: Readonly<Record<string, string>> = {
  original_has_no_final_newline: 'vpcr.authoring.warningNoFinalNewlineOriginal',
  modified_has_no_final_newline: 'vpcr.authoring.warningNoFinalNewlineModified',
  'file has no changes': 'vpcr.authoring.warningNoChanges',
};

/** Quiet period after the last file edit before the diff is fetched again. */
const PREVIEW_DEBOUNCE_MS = 400;

const SAMPLE_FILES_BY_LANGUAGE: Record<VpcrLanguage, VpcrSampleFiles> = {
  JAVA: [
    {
      path: 'src/main/java/com/example/discounts/DiscountService.java',
      originalContent: `package com.example.discounts;

import java.math.BigDecimal;

public class DiscountService {
    public BigDecimal calculateTotal(BigDecimal subtotal) {
        return subtotal;
    }
}
`,
      modifiedContent: `package com.example.discounts;

import java.math.BigDecimal;

public class DiscountService {
    private final DiscountPolicy discountPolicy;

    public DiscountService(DiscountPolicy discountPolicy) {
        this.discountPolicy = discountPolicy;
    }

    public BigDecimal calculateTotal(BigDecimal subtotal, boolean loyaltyMember) {
        return subtotal.subtract(discountPolicy.discountFor(subtotal, loyaltyMember));
    }
}
`,
    },
    {
      path: 'src/main/java/com/example/discounts/DiscountPolicy.java',
      originalContent: null,
      modifiedContent: `package com.example.discounts;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class DiscountPolicy {
    private static final BigDecimal MINIMUM_SUBTOTAL = new BigDecimal("100.00");
    private static final BigDecimal STANDARD_RATE = new BigDecimal("0.10");
    private static final BigDecimal MEMBER_RATE = new BigDecimal("0.15");

    public BigDecimal discountFor(BigDecimal subtotal, boolean loyaltyMember) {
        if (subtotal.compareTo(MINIMUM_SUBTOTAL) <= 0) {
            return BigDecimal.ZERO;
        }

        BigDecimal rate = loyaltyMember ? MEMBER_RATE : STANDARD_RATE;
        return subtotal.multiply(rate).setScale(2, RoundingMode.HALF_UP);
    }
}
`,
    },
    {
      path: 'src/test/java/com/example/discounts/DiscountServiceTest.java',
      originalContent: null,
      modifiedContent: `package com.example.discounts;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class DiscountServiceTest {
    private final DiscountService service = new DiscountService(new DiscountPolicy());

    @Test
    void keepsSubtotalBelowMinimum() {
        assertEquals(new BigDecimal("99"), service.calculateTotal(new BigDecimal("99")));
    }

    @Test
    void appliesStandardDiscountAboveMinimum() {
        assertEquals(new BigDecimal("135"), service.calculateTotal(new BigDecimal("150")));
    }

    @Test
    void appliesMemberDiscountAboveMinimum() {
        assertEquals(new BigDecimal("170"), service.calculateTotal(new BigDecimal("200"), true));
    }
}
`,
    },
  ],
  JAVASCRIPT: [
    {
      path: 'src/discount-service.js',
      originalContent: `export function calculateTotal(subtotal) {
  return subtotal;
}
`,
      modifiedContent: `import { discountFor } from './discount-policy.js';

export function calculateTotal(subtotal, loyaltyMember) {
  return subtotal - discountFor(subtotal, loyaltyMember);
}
`,
    },
    {
      path: 'src/discount-policy.js',
      originalContent: null,
      modifiedContent: `const MINIMUM_SUBTOTAL = 100;
const STANDARD_RATE = 0.1;
const MEMBER_RATE = 0.15;

export function discountFor(subtotal, loyaltyMember) {
  if (subtotal <= MINIMUM_SUBTOTAL) {
    return 0;
  }

  const rate = loyaltyMember ? MEMBER_RATE : STANDARD_RATE;
  return Math.round(subtotal * rate * 100) / 100;
}
`,
    },
    {
      path: 'tests/discount-service.test.js',
      originalContent: null,
      modifiedContent: `import { expect, test } from 'vitest';
import { calculateTotal } from '../src/discount-service.js';

test('keeps a subtotal below the minimum', () => {
  expect(calculateTotal(99, false)).toBe(99);
});

test('applies the standard discount above the minimum', () => {
  expect(calculateTotal(150, false)).toBe(135);
});

test('applies the member discount above the minimum', () => {
  expect(calculateTotal(200, true)).toBe(170);
});
`,
    },
  ],
  TYPESCRIPT: [
    {
      path: 'src/discount-service.ts',
      originalContent: `export function calculateTotal(subtotal: number): number {
  return subtotal;
}
`,
      modifiedContent: `import { discountFor } from './discount-policy.js';

export function calculateTotal(subtotal: number, loyaltyMember: boolean): number {
  return subtotal - discountFor(subtotal, loyaltyMember);
}
`,
    },
    {
      path: 'src/discount-policy.ts',
      originalContent: null,
      modifiedContent: `const MINIMUM_SUBTOTAL = 100;
const STANDARD_RATE = 0.1;
const MEMBER_RATE = 0.15;

export function discountFor(subtotal, loyaltyMember) {
  if (subtotal <= MINIMUM_SUBTOTAL) {
    return 0;
  }

  const rate = loyaltyMember ? MEMBER_RATE : STANDARD_RATE;
  return Math.round(subtotal * rate * 100) / 100;
}
`,
    },
    {
      path: 'tests/discount-service.test.ts',
      originalContent: null,
      modifiedContent: `import { expect, test } from 'vitest';
import { calculateTotal } from '../src/discount-service.js';

test('keeps a subtotal below the minimum', () => {
  expect(calculateTotal(99, false)).toBe(99);
});

test('applies the standard discount above the minimum', () => {
  expect(calculateTotal(150, false)).toBe(135);
});

test('applies the member discount above the minimum', () => {
  expect(calculateTotal(200, true)).toBe(170);
});
`,
    },
  ],
  CSHARP: [
    {
      path: 'src/Discounts/DiscountService.cs',
      originalContent: `namespace Discounts;

public sealed class DiscountService
{
    public decimal CalculateTotal(decimal subtotal) => subtotal;
}
`,
      modifiedContent: `namespace Discounts;

public sealed class DiscountService(DiscountPolicy discountPolicy)
{
    public decimal CalculateTotal(decimal subtotal, bool loyaltyMember) =>
        subtotal - discountPolicy.DiscountFor(subtotal, loyaltyMember);
}
`,
    },
    {
      path: 'src/Discounts/DiscountPolicy.cs',
      originalContent: null,
      modifiedContent: `namespace Discounts;

public sealed class DiscountPolicy
{
    private const decimal MinimumSubtotal = 100m;
    private const decimal StandardRate = 0.10m;
    private const decimal MemberRate = 0.15m;

    public decimal DiscountFor(decimal subtotal, bool loyaltyMember)
    {
        if (subtotal <= MinimumSubtotal)
        {
            return 0m;
        }

        var rate = loyaltyMember ? MemberRate : StandardRate;
        return decimal.Round(subtotal * rate, 2, MidpointRounding.AwayFromZero);
    }
}
`,
    },
    {
      path: 'tests/DiscountServiceTests.cs',
      originalContent: null,
      modifiedContent: `using Discounts;
using Microsoft.VisualStudio.TestTools.UnitTesting;

namespace Discounts.Tests;

[TestClass]
public sealed class DiscountServiceTests
{
    private readonly DiscountService service = new(new DiscountPolicy());

    [TestMethod]
    public void KeepsSubtotalBelowMinimum() =>
        Assert.AreEqual(99m, service.CalculateTotal(99m, false));

    [TestMethod]
    public void AppliesStandardDiscountAboveMinimum() =>
        Assert.AreEqual(135m, service.CalculateTotal(150m, false));

    [TestMethod]
    public void AppliesMemberDiscountAboveMinimum() =>
        Assert.AreEqual(170m, service.CalculateTotal(200m, true));
}
`,
    },
  ],
  SQL: [
    {
      path: 'db/queries/discount_totals.sql',
      originalContent: `SELECT
    customer_id,
    SUM(subtotal) AS total
FROM orders
GROUP BY customer_id;
`,
      modifiedContent: `SELECT
    customer_id,
    SUM(subtotal) AS total,
    COUNT(*) AS order_count
FROM orders
GROUP BY customer_id
HAVING SUM(subtotal) >= 100;
`,
    },
    {
      path: 'db/tables/discount_policies.sql',
      originalContent: null,
      modifiedContent: `CREATE TABLE discount_policies (
    id BIGINT PRIMARY KEY,
    minimum_subtotal NUMERIC(10, 2) NOT NULL,
    standard_rate NUMERIC(4, 3) NOT NULL,
    member_rate NUMERIC(4, 3) NOT NULL
);

INSERT INTO discount_policies (id, minimum_subtotal, standard_rate, member_rate)
VALUES (1, 100.00, 0.100, 0.150);
`,
    },
    {
      path: 'db/tests/discount_totals_test.sql',
      originalContent: null,
      modifiedContent: `-- Standard customer: above the minimum, no member rate applied.
SELECT SUM(subtotal) AS total, COUNT(*) AS order_count
FROM orders
WHERE customer_id = 42
GROUP BY customer_id
HAVING SUM(subtotal) >= 100;
`,
    },
  ],
};

/** Virtual peer code review authoring workbench: three stages (PR/files, findings, READY). */
@Component({
  selector: 'app-review-authoring-workbench',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericInput,
    GenericPageLoading,
    GenericSelect,
    GenericTabs,
    GenericTextarea,
    TPipe,
    VpcrDiffViewerComponent,
  ],
  template: `
    @if (loading()) {
      <generic-page-loading [title]="'vpcr.loadingContent' | t" [loading]="true" />
    } @else {
      <section class="page">
        <header class="page-header">
          <div>
            <h1>{{ 'vpcr.authoring.title' | t }}</h1>
            <div class="status-line">
              <generic-badge [tone]="statusTone()">{{ statusText() | t }}</generic-badge>
              @if (dirty()) {
                <generic-badge tone="gold">{{ 'vpcr.authoring.unsavedChanges' | t }}</generic-badge>
              }
              @if (versionNumber() !== null) {
                <span class="muted">{{ 'vpcr.version' | t }} {{ versionNumber() }}</span>
              }
              @if (contentHash()) {
                <span class="muted hash">{{ contentHash() }}</span>
              }
            </div>
          </div>
          <div class="page-actions">
            <generic-button variant="ghost" size="sm" (click)="back.emit()">
              {{ 'common.actions.back' | t }}
            </generic-button>
            <generic-button
              variant="ghost"
              size="sm"
              (click)="loadExample()"
              [disabled]="!canWrite() || saving() || markingReady()"
            >
              {{ 'vpcr.authoring.loadExample' | t }}
            </generic-button>
          </div>
        </header>

        @if (missingContent()) {
          <generic-callout tone="info" [title]="'vpcr.authoring.noContentTitle' | t">
            {{ 'vpcr.authoring.noContentBody' | t }}
          </generic-callout>
        }
        @if (unsupportedLanguage()) {
          <generic-callout tone="warning" [title]="'vpcr.authoring.unsupportedLanguageTitle' | t">
            {{ 'vpcr.authoring.unsupportedLanguageMessage' | t }}
          </generic-callout>
        }
        @if (loadError(); as message) {
          <generic-callout tone="danger" [title]="'vpcr.errorLoadingTitle' | t">
            <p>{{ message }}</p>
            <generic-button action variant="ghost" size="sm" (click)="reload()">
              {{ 'common.actions.retry' | t }}
            </generic-button>
          </generic-callout>
        }
        @if (message(); as text) {
          <generic-callout [tone]="messageTone()" [title]="'vpcr.authoring.messageTitle' | t">
            {{ text }}
          </generic-callout>
        }
        @if (conflictOpen()) {
          <generic-callout tone="danger" [title]="'vpcr.errors.conflict' | t">
            <p>{{ conflictMessage() }}</p>
            <generic-button action variant="secondary" size="sm" (click)="takeIncomingVersion()">
              {{ 'vpcr.errors.conflictTakeIncoming' | t }}
            </generic-button>
          </generic-callout>
        }
        @if (pendingLocalDraft()) {
          <generic-callout tone="info" [title]="'vpcr.localDraft.restoreTitle' | t">
            <p>{{ 'vpcr.localDraft.authoringRestoreMessage' | t }}</p>
            <div action>
              <generic-button
                variant="primary"
                size="sm"
                (click)="restoreLocalDraft()"
                [disabled]="saving() || markingReady()"
              >
                {{ 'vpcr.localDraft.restore' | t }}
              </generic-button>
              <generic-button
                variant="ghost"
                size="sm"
                (click)="discardLocalDraft()"
                [disabled]="saving() || markingReady()"
              >
                {{ 'vpcr.localDraft.discard' | t }}
              </generic-button>
            </div>
          </generic-callout>
        }
        @if (localDraftMessage(); as localMessage) {
          <generic-callout tone="warning" [title]="'vpcr.localDraft.unavailableTitle' | t">
            {{ localMessage | t }}
          </generic-callout>
        }
        @if (localDraftState() === 'saving') {
          <p aria-live="polite">{{ 'vpcr.localDraft.saving' | t }}</p>
        } @else if (localDraftState() === 'saved') {
          <p aria-live="polite">{{ 'vpcr.localDraft.saved' | t }}</p>
        }

        <generic-tabs
          idPrefix="vpcr-authoring"
          [tabs]="tabs()"
          [activeId]="activeTab()"
          (activeIdChange)="selectTab($event)"
        />
        <section
          class="tab-panel"
          id="vpcr-authoring-panel-data"
          role="tabpanel"
          aria-labelledby="vpcr-authoring-tab-data"
          [hidden]="activeTab() !== 'data'"
        >
          <section class="section">
            <h2>{{ 'vpcr.authoring.basicInfo' | t }}</h2>
            <!-- The challenge identity (title, statement, language) is authored on the creation
                 screen and only arrives with the aggregate: this screen edits its content. -->
            <generic-textarea
              [label]="'vpcr.authoring.conventionsLabel' | t"
              [hint]="'vpcr.authoring.conventionsHint' | t"
              [value]="conventionsText()"
              (valueChange)="setConventions($event)"
              [rows]="4"
              [disabled]="!canWrite()"
            />
          </section>

          <section class="section">
            <h2>{{ 'vpcr.pullRequest' | t }}</h2>
            <div class="grid three">
              <generic-input
                [label]="'vpcr.prTitle' | t"
                [value]="prTitle()"
                (valueChange)="setPrTitle($event)"
                [disabled]="!canWrite()"
              />
              <generic-input
                [label]="'vpcr.authoring.prNumberLabel' | t"
                type="number"
                [value]="prNumber()"
                (valueChange)="setPrNumber($event)"
                [disabled]="!canWrite()"
                class="short-field"
              />
              <generic-input
                [label]="'vpcr.authoring.prAuthorLabel' | t"
                [value]="prAuthor()"
                (valueChange)="setPrAuthor($event)"
                [disabled]="!canWrite()"
                class="short-field"
              />
            </div>
            <div class="grid two">
              <generic-input
                [label]="'vpcr.headBranch' | t"
                [value]="headBranch()"
                (valueChange)="setHeadBranch($event)"
                [disabled]="!canWrite()"
              />
              <generic-input
                [label]="'vpcr.baseBranch' | t"
                [value]="baseBranch()"
                (valueChange)="setBaseBranch($event)"
                [disabled]="!canWrite()"
              />
            </div>
            <generic-select
              [label]="'vpcr.prStateLabel' | t"
              [options]="prStateOptions()"
              [value]="prState()"
              (valueChange)="setPrState($event)"
              [disabled]="!canWrite()"
            />
            <generic-textarea
              [label]="'vpcr.prDescription' | t"
              [value]="prDescription()"
              (valueChange)="setPrDescription($event)"
              [rows]="3"
              [disabled]="!canWrite()"
            />
          </section>

          <section class="section">
            <div class="section-heading">
              <h2>
                {{ 'vpcr.files' | t }}
                <generic-badge tone="neutral">
                  {{ 'vpcr.programmingLanguage.' + language().toLowerCase() | t }}
                </generic-badge>
              </h2>
              <generic-button
                variant="secondary"
                size="sm"
                (click)="addFile()"
                [disabled]="!canWrite() || files().length >= maxFiles"
              >
                {{ 'vpcr.authoring.addFile' | t }}
              </generic-button>
            </div>
            <p class="muted">{{ 'vpcr.authoring.filesHint' | t }}</p>
            @if (files().length) {
              <ul class="pill-list" role="list">
                @for (file of files(); track $index; let index = $index) {
                  <li>
                    <button
                      type="button"
                      genericButton
                      variant="secondary"
                      size="sm"
                      class="pill"
                      [class.pill-active]="index === selectedFileIndex()"
                      [attr.aria-pressed]="index === selectedFileIndex()"
                      (click)="selectFile(index)"
                    >
                      {{ file.path || ('vpcr.untitled' | t) }}
                    </button>
                  </li>
                }
              </ul>
              @if (selectedFile(); as file) {
                <article class="card">
                  @if (fileWarning(file); as warning) {
                    <div class="warning">{{ warning | t }}</div>
                  }
                  <generic-input
                    [label]="'vpcr.authoring.filePath' | t"
                    [value]="file.path"
                    (valueChange)="updateFilePath(selectedFileIndex(), $event)"
                    [disabled]="!canWrite()"
                  />
                  <generic-textarea
                    [label]="'vpcr.authoring.originalContent' | t"
                    [value]="file.originalContent ?? ''"
                    (valueChange)="updateFileOriginal(selectedFileIndex(), $event)"
                    [rows]="8"
                    [disabled]="!canWrite()"
                  />
                  <generic-textarea
                    [label]="'vpcr.authoring.modifiedContent' | t"
                    [value]="file.modifiedContent ?? ''"
                    (valueChange)="updateFileModified(selectedFileIndex(), $event)"
                    [rows]="8"
                    [disabled]="!canWrite()"
                  />
                  <div class="file-actions">
                    <generic-button
                      variant="ghost"
                      size="sm"
                      (click)="requestRemoveFile(selectedFileIndex())"
                      [disabled]="!canWrite()"
                    >
                      {{ 'vpcr.authoring.removeFileAction' | t }}
                    </generic-button>
                  </div>
                </article>
                @if (selectedFileDiff(); as diffFile) {
                  <app-vpcr-diff-viewer [files]="[diffFile]" [interactive]="false" />
                } @else if (!hasFileContent(file)) {
                  <p class="muted">{{ 'vpcr.authoring.nothingToCompare' | t }}</p>
                } @else if (isFileUnchanged(file)) {
                  <p class="muted">{{ 'vpcr.authoring.warningNoChanges' | t }}</p>
                } @else if (previewError(); as previewErrorText) {
                  <generic-callout tone="danger" [title]="previewErrorText">
                    <generic-button variant="secondary" size="sm" (click)="retryPreview()">
                      {{ 'common.actions.retry' | t }}
                    </generic-button>
                  </generic-callout>
                } @else if (awaitingDiff()) {
                  <p class="muted" aria-live="polite">{{ 'vpcr.authoring.diffUpdating' | t }}</p>
                }
              }
            } @else {
              <generic-callout tone="info" [title]="'vpcr.authoring.noFiles' | t">
                {{ 'vpcr.authoring.noFilesHint' | t }}
              </generic-callout>
            }
            <generic-confirm-modal
              destructive
              [open]="removeFileOpen()"
              (openChange)="removeFileOpen.set($event)"
              [title]="'vpcr.authoring.removeFileAction' | t"
              [message]="removeFileMessage()"
              [confirmLabel]="'common.actions.delete' | t"
              [cancelLabel]="'common.actions.cancel' | t"
              (confirmed)="confirmRemoveFile()"
            />
          </section>
        </section>

        <section
          class="tab-panel"
          id="vpcr-authoring-panel-findings"
          role="tabpanel"
          aria-labelledby="vpcr-authoring-tab-findings"
          [hidden]="activeTab() !== 'findings'"
        >
          <section class="section">
            <div class="section-heading">
              <h2>{{ 'vpcr.expectedFindings' | t }}</h2>
              <div class="heading-actions">
                <generic-button
                  variant="secondary"
                  size="sm"
                  (click)="openFindingPicker()"
                  [disabled]="!canWrite()"
                >
                  {{ 'vpcr.authoring.addFinding' | t }}
                </generic-button>
                <generic-button
                  variant="ghost"
                  size="sm"
                  (click)="removeSelectedFinding()"
                  [disabled]="!canWrite() || !selectedFinding()"
                >
                  {{ 'vpcr.authoring.removeFindingAction' | t }}
                </generic-button>
              </div>
            </div>
            <p class="muted">{{ 'vpcr.authoring.findingsHint' | t }}</p>
            @if (previewWarnings().length) {
              <generic-callout tone="warning" [title]="'vpcr.authoring.warnings' | t">
                <ul>
                  @for (warning of previewWarningKeys(); track warning) {
                    <li>{{ warning | t }}</li>
                  }
                </ul>
              </generic-callout>
            }
            @if (findingPickerOpen()) {
              @if (fileOptions().length > 0) {
                <generic-callout tone="info" [title]="'vpcr.authoring.pickFindingFile' | t">
                  <div class="heading-actions">
                    @for (option of fileOptions(); track option.value) {
                      <generic-button
                        variant="secondary"
                        size="sm"
                        (click)="addFindingTo(option.value)"
                        [disabled]="!canWrite()"
                      >
                        {{ option.label }}
                      </generic-button>
                    }
                    <generic-button variant="ghost" size="sm" (click)="cancelFindingPicker()">
                      {{ 'common.actions.cancel' | t }}
                    </generic-button>
                  </div>
                </generic-callout>
              } @else {
                <p class="muted">{{ 'vpcr.authoring.noFilesForFinding' | t }}</p>
                <generic-button variant="ghost" size="sm" (click)="cancelFindingPicker()">
                  {{ 'common.actions.cancel' | t }}
                </generic-button>
              }
            }
            @if (findings().length) {
              <ul class="finding-list" role="list">
                @for (finding of findings(); track finding.id) {
                  <li>
                    <button
                      type="button"
                      genericButton
                      variant="secondary"
                      size="sm"
                      class="finding-item"
                      [class.pill-active]="finding.id === selectedFindingId()"
                      [attr.aria-pressed]="finding.id === selectedFindingId()"
                      (click)="selectFinding(finding.id)"
                    >
                      <strong>{{ finding.title || ('vpcr.untitled' | t) }}</strong>
                      <generic-badge [tone]="severityTone(finding.severity)">
                        {{ severityLabel(finding.severity) }}
                      </generic-badge>
                      <span class="muted">
                        {{ finding.filePath || ('vpcr.untitled' | t) }}
                        @if (findingLines(finding); as lines) {
                          · {{ lines }}
                        }
                      </span>
                    </button>
                  </li>
                }
              </ul>
            } @else if (!findingPickerOpen()) {
              <generic-callout tone="info" [title]="'vpcr.authoring.noFindings' | t">
                {{ 'vpcr.authoring.noFindingsHint' | t }}
              </generic-callout>
            }
            @if (selectedFinding(); as finding) {
              <article class="card finding-editor">
                <div class="grid three">
                  <generic-input
                    [label]="'vpcr.authoring.findingTitle' | t"
                    [value]="finding.title"
                    (valueChange)="updateFinding(selectedFindingIndex(), { title: $event })"
                    [disabled]="!canWrite()"
                  />
                  <generic-select
                    [label]="'vpcr.file' | t"
                    [options]="fileOptions()"
                    [value]="finding.filePath"
                    (valueChange)="updateFinding(selectedFindingIndex(), { filePath: $event })"
                    [disabled]="!canWrite()"
                  />
                  <generic-select
                    [label]="'vpcr.severity' | t"
                    [options]="severityOptions()"
                    [value]="finding.severity"
                    (valueChange)="updateFindingSeverity(selectedFindingIndex(), $event)"
                    [disabled]="!canWrite()"
                  />
                </div>
                <generic-textarea
                  [label]="'vpcr.authoring.findingExplanation' | t"
                  [value]="finding.explanation"
                  (valueChange)="updateFinding(selectedFindingIndex(), { explanation: $event })"
                  [rows]="2"
                  [disabled]="!canWrite()"
                />
                <!-- The finding's own file, so its lines can be anchored without leaving it. -->
                @if (findingDiff(); as findingDiffFile) {
                  <div class="anchor-builder">
                    <h3>{{ 'vpcr.authoring.anchorTitle' | t }}</h3>
                    <app-vpcr-diff-viewer
                      [files]="[findingDiffFile]"
                      [interactive]="canWrite()"
                      [toggleMode]="true"
                      [allowedSides]="[anchorSide()]"
                      [selection]="anchorSelection()"
                      (lineToggled)="toggleAnchorLine($event)"
                      (rangePicked)="setAnchorRange($event)"
                    />
                    <div class="anchor-range">
                      @if (anchorSelection(); as selection) {
                        {{ selection.filePath }}:{{ selection.startLine }}-{{
                          selection.endLine
                        }}
                        [{{ selection.side }}]
                      } @else {
                        {{ 'vpcr.authoring.anchorHint' | t }}
                      }
                    </div>
                    <generic-button
                      variant="secondary"
                      size="sm"
                      (click)="attachAnchor()"
                      [disabled]="!canWrite() || attaching()"
                    >
                      {{ 'vpcr.authoring.attachAnchor' | t }}
                    </generic-button>
                  </div>
                } @else if (selectedFindingFile(); as findingFile) {
                  @if (!hasFileContent(findingFile)) {
                    <p class="muted">{{ 'vpcr.authoring.nothingToCompare' | t }}</p>
                  } @else if (isFileUnchanged(findingFile)) {
                    <p class="muted">{{ 'vpcr.authoring.warningNoChanges' | t }}</p>
                  } @else if (previewError(); as previewErrorText) {
                    <generic-callout tone="danger" [title]="previewErrorText">
                      <generic-button variant="secondary" size="sm" (click)="retryPreview()">
                        {{ 'common.actions.retry' | t }}
                      </generic-button>
                    </generic-callout>
                  } @else if (awaitingDiff()) {
                    <p class="muted" aria-live="polite">{{ 'vpcr.authoring.diffUpdating' | t }}</p>
                  }
                }
                <div class="anchors">
                  @for (anchor of finding.anchors; track $index) {
                    <span class="anchor-chip">
                      {{ finding.filePath }}:{{ anchor.startLine }}-{{ anchor.endLine }} [{{
                        anchor.side
                      }}]
                    </span>
                  } @empty {
                    <span class="muted">{{ 'vpcr.authoring.noAnchors' | t }}</span>
                  }
                </div>
              </article>
            }
          </section>
        </section>

        <section
          class="tab-panel"
          id="vpcr-authoring-panel-publish"
          role="tabpanel"
          aria-labelledby="vpcr-authoring-tab-publish"
          [hidden]="activeTab() !== 'publish'"
        >
          <section class="section">
            <h2>{{ 'vpcr.authoring.tabPublish' | t }}</h2>
            @if (publishOk()) {
              <p class="muted">{{ 'vpcr.authoring.checklistAllOk' | t }}</p>
            } @else {
              <p class="muted">
                {{
                  'vpcr.authoring.checklistSummary'
                    | t: { errors: publishErrors().length, warnings: publishWarnings().length }
                }}
              </p>
            }
            <ul class="checklist" role="list">
              @for (check of publishChecks(); track check.key) {
                <li class="check" [class.check-ok]="check.ok" [class.check-fail]="!check.ok">
                  <generic-badge [tone]="check.ok ? 'success' : check.error ? 'danger' : 'gold'">
                    {{
                      check.ok
                        ? ('vpcr.checklist.ok' | t)
                        : check.error
                          ? ('vpcr.checklist.error' | t)
                          : ('vpcr.checklist.warning' | t)
                    }}
                  </generic-badge>
                  <span class="check-label">{{ check.key | t }}</span>
                  @if (!check.ok && check.detail) {
                    <!-- What failed, named: the paths or the findings the rule is about. -->
                    <strong class="check-detail">{{ check.detail }}</strong>
                  }
                  @if (!check.ok) {
                    <generic-button variant="ghost" size="sm" (click)="goToTab(check.step)">
                      {{
                        'vpcr.authoring.goToStep'
                          | t: { step: check.step === 'data' ? tabs()[0].label : tabs()[1].label }
                      }}
                    </generic-button>
                  }
                </li>
              }
            </ul>
            @if (problemKeys().length) {
              <generic-callout tone="danger" [title]="'vpcr.authoring.problemsTitle' | t">
                <ul class="problem-list">
                  @for (problem of problemKeys(); track problem) {
                    <li>{{ problem | t }}</li>
                  }
                </ul>
              </generic-callout>
            }
            <div class="page-actions">
              <generic-button
                variant="primary"
                (click)="saveDraft()"
                [disabled]="!canWrite() || saving() || markingReady()"
              >
                {{ 'common.actions.save' | t }}
              </generic-button>
              <generic-button
                variant="success"
                (click)="markReady()"
                [disabled]="!canWrite() || saving() || markingReady()"
              >
                {{ 'vpcr.markReady' | t }}
              </generic-button>
            </div>
          </section>
        </section>
      </section>
    }
  `,
  styleUrls: ['./review-authoring-workbench.component.css', '../vpcr-layout.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReviewAuthoringWorkbenchComponent {
  readonly challengeId = input.required<string>();
  readonly back = output<void>();

  protected readonly maxFiles = VPCR_MAX_FILES;

  private readonly authoringService = inject(ReviewChallengeAuthoringService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);

  readonly authoring = this.authoringService.getAuthoring(() => this.challengeId());

  readonly title = signal('');
  readonly statement = signal('');
  readonly language = signal<VpcrLanguage>(DEFAULT_VPCR_LANGUAGE);
  readonly conventionsText = signal('');
  readonly prNumber = signal('');
  readonly prTitle = signal('');
  readonly prDescription = signal('');
  readonly prAuthor = signal('');
  readonly prState = signal<VpcrPrState>('OPEN');
  readonly headBranch = signal('');
  readonly baseBranch = signal('');
  readonly files = signal<readonly VpcrFileInput[]>([]);
  readonly findings = signal<readonly VpcrExpectedFindingDraft[]>([]);

  readonly previewFiles = signal<readonly VpcrDiffFile[]>([]);
  readonly previewWarnings = signal<readonly string[]>([]);
  readonly hasCurrentPreview = signal(false);
  /**
   * The sentence the failed preview tells where the diff lives, null while no failure is shown.
   * The request itself is quiet (`inlineErrors()`), so this section is the one that tells it.
   */
  readonly previewError = signal<string | null>(null);
  /** Whether the last diff decision saw an invalid PR number, so only the change of validity moves it. */
  private previewPrNumberWasInvalid = false;
  /** Fires on every change of the files; the pipeline behind it debounces and cancels. */
  private readonly previewTrigger = new Subject<void>();
  readonly anchorSide = signal<VpcrSide>('NEW');
  readonly anchorFindingId = signal('');
  readonly anchorSelection = signal<VpcrDiffSelection | null>(null);

  readonly lockVersion = signal<number | null>(null);
  readonly versionNumber = signal<number | null>(null);
  readonly contentHash = signal<string | null>(null);
  readonly saving = signal(false);
  readonly attaching = signal(false);
  readonly markingReady = signal(false);
  readonly message = signal<string | null>(null);
  readonly messageTone = signal<'info' | 'success' | 'warning' | 'danger'>('info');
  readonly problemKeys = signal<readonly string[]>([]);
  readonly dirty = signal(false);
  /** True while the author decides what to do with the version that arrived while editing. */
  readonly conflictOpen = signal(false);
  /** The version that arrived while the author was editing. */
  readonly incomingVersion = computed(() =>
    this.conflictOpen() ? (this.authoring.value()?.versionNumber ?? null) : null,
  );
  /** What the conflict says: the version that arrived, or that it is on its way. */
  readonly conflictMessage = computed(() => {
    const version = this.incomingVersion();
    return version === null
      ? this.i18n.t('vpcr.errors.conflictIncomingUnknown')
      : this.i18n.t('vpcr.errors.conflictIncoming', { version });
  });
  /**
   * Bumped by every edit. A save only clears `dirty` when nothing changed while the request was
   * in flight, so typing during a save never ends up marked as persisted.
   */
  private editRevision = 0;
  readonly pendingLocalDraft = signal<VpcrAuthoringDraft | null>(null);
  readonly localDraftMessage = signal<string | null>(null);
  readonly localDraftState = signal<'idle' | 'saving' | 'saved'>('idle');
  readonly unsupportedLanguage = signal<string | null>(null);
  private readonly checkedDraftKey = signal<string | null>(null);
  private loadedDraftKey: string | null = null;
  /** The challenge whose content the form holds: another one starts from its own content. */
  private formChallengeId: string | null = null;
  /** True while the form still has to be filled with the response of the current challenge. */
  private pendingAdoption = false;
  private readonly authoringDraftKey = computed(() =>
    vpcrAuthoringDraftKey(
      this.challengeId(),
      this.authoring.hasValue() ? (this.authoring.value()?.contentVersionId ?? null) : null,
    ),
  );

  readonly missingContent = computed(
    // Only a refused read that is not a 404 shows the error callout: without this the screen
    // said "there is no content" and "it could not be read" at the same time.
    () =>
      !this.authoring.hasValue() &&
      (!this.authoring.error() || httpStatusOf(this.authoring.error()) === 404),
  );
  readonly settledEmpty = computed(
    () => !this.authoring.hasValue() && httpStatusOf(this.authoring.error()) === 404,
  );
  readonly loadError = computed(() => {
    const error = this.authoring.error();
    if (!error || httpStatusOf(error) === 404) return null;
    return httpStatusOf(error) === 403
      ? this.i18n.t('vpcr.errors.forbidden')
      : this.i18n.t('vpcr.errorLoadingMessage');
  });
  readonly loading = computed(() => this.authoring.isLoading() && !this.authoring.hasValue());
  readonly statusText = computed(() => {
    const status = this.authoring.value()?.status;
    return status === 'READY'
      ? 'vpcr.statusReady'
      : status === 'DRAFT'
        ? 'vpcr.statusDraft'
        : 'vpcr.statusEmpty';
  });
  readonly statusTone = computed(() => {
    const status = this.authoring.value()?.status;
    return status === 'READY' ? 'success' : status === 'DRAFT' ? 'primary' : 'neutral';
  });
  readonly canWrite = computed(() => !this.loading() && this.loadError() === null);

  /** The step of the authoring flow the screen shows: data, findings, or review and publish. */
  protected readonly activeTab = signal<'data' | 'findings' | 'publish'>('data');
  protected readonly tabs = computed<GenericTabItem[]>(() => [
    { id: 'data', label: this.i18n.t('vpcr.authoring.tabData') },
    { id: 'findings', label: this.i18n.t('vpcr.authoring.tabFindings') },
    { id: 'publish', label: this.i18n.t('vpcr.authoring.tabPublish') },
  ]);

  /** Moves the screen to a tab, used by the checklist's "go to step" buttons. */
  protected goToTab(tab: 'data' | 'findings'): void {
    this.activeTab.set(tab);
  }

  /** Applies the tab the strip selected; unknown ids are not a step of this flow. */
  protected selectTab(id: string): void {
    if (id === 'data' || id === 'findings' || id === 'publish') this.activeTab.set(id);
  }

  /** The file the single-file editor shows; the pills pick it. */
  protected readonly selectedFileIndex = signal(0);
  protected readonly selectedFile = computed(() => this.files()[this.selectedFileIndex()] ?? null);
  protected selectFile(index: number): void {
    this.selectedFileIndex.set(index);
  }

  /** The file awaiting confirmation of its removal, null when no removal is pending. */
  private readonly removeFileIndex = signal<number | null>(null);
  protected readonly removeFileOpen = signal(false);
  protected readonly removeFileMessage = computed(() => {
    const path = this.files()[this.removeFileIndex() ?? -1]?.path ?? '';
    return this.i18n.t('vpcr.authoring.removeFileConfirmMessage', { path });
  });
  protected requestRemoveFile(index: number): void {
    this.removeFileIndex.set(index);
    this.removeFileOpen.set(true);
  }
  protected confirmRemoveFile(): void {
    const index = this.removeFileIndex();
    this.removeFileIndex.set(null);
    this.removeFileOpen.set(false);
    if (index !== null) this.removeFile(index);
  }

  /** The finding the editor shows; the list picks it. */
  protected readonly selectedFindingId = signal<string | null>(null);
  protected readonly selectedFinding = computed(
    () => this.findings().find(finding => finding.id === this.selectedFindingId()) ?? null,
  );
  protected readonly selectedFindingIndex = computed(() =>
    this.findings().findIndex(finding => finding.id === this.selectedFindingId()),
  );
  protected selectFinding(id: string): void {
    if (this.anchorFindingId() !== id) {
      // The selected range belongs to the finding the composer was targeting, not the next one.
      this.anchorSelection.set(null);
    }
    this.selectedFindingId.set(id);
    // The anchor composer targets the finding the editor shows.
    this.anchorFindingId.set(id);
  }

  /** Whether the file picker of a new finding is open; picking a file creates the finding. */
  protected readonly findingPickerOpen = signal(false);
  protected openFindingPicker(): void {
    this.findingPickerOpen.set(true);
  }
  protected cancelFindingPicker(): void {
    this.findingPickerOpen.set(false);
  }
  protected addFindingTo(filePath: string): void {
    const id = generateUuidV4();
    this.findings.update(findings => [
      ...findings,
      { id, title: '', severity: 'MAJOR', filePath, explanation: '', anchors: [] },
    ]);
    this.selectedFindingId.set(id);
    this.anchorFindingId.set(id);
    // A new finding starts without lines: nothing selected for it yet.
    this.anchorSelection.set(null);
    this.findingPickerOpen.set(false);
    this.touch();
  }
  /** Removes the finding the editor shows. */
  protected removeSelectedFinding(): void {
    const index = this.selectedFindingIndex();
    if (index >= 0) this.removeFinding(index);
  }

  /** Semantic colour of a severity badge: the four levels in descending weight. */
  protected readonly severityTone = vpcrSeverityTone;

  /** Translated name of a severity, the same words the select offers. */
  protected severityLabel(severity: VpcrSeverity): string {
    return this.i18n.t(vpcrSeverityLabelKey(severity));
  }

  /** Lines of a finding, as the list shows them under its file. */
  protected findingLines(finding: VpcrExpectedFindingDraft): string {
    return finding.anchors.map(anchor => `${anchor.startLine}-${anchor.endLine}`).join(', ');
  }

  /**
   * Every rule of the publish checklist with its live state. The errors block the publication;
   * the warnings only inform. Each rule names the tab that can fix it, and a failing rule carries
   * the bold detail of what failed — the paths or the findings affected — so the author sees the
   * names without leaving the checklist.
   */
  protected readonly publishChecks = computed(() => {
    const files = this.files();
    const findings = this.findings();
    const fileProblems = vpcrFileProblems(files, this.language());
    const fileIssues = new Set(fileProblems.map(p => p.message));
    const readyIssues = new Set(
      vpcrReadyProblems(files, findings, this.hasCurrentPreview(), this.language()),
    );
    const head = this.headBranch().trim();
    const base = this.baseBranch().trim();
    /** The paths the given file problems point at, without repeats or empty names. */
    const problemPaths = (...messages: readonly string[]): string =>
      [
        ...new Set(
          fileProblems
            .filter(problem => messages.includes(problem.message) && problem.path.trim())
            .map(problem => problem.path.trim()),
        ),
      ].join(', ');
    const unchangedPaths = files
      .filter(file => !isVpcrFileChanged(file))
      .map(file => file.path.trim())
      .filter(path => path !== '')
      .join(', ');
    const draftPaths = new Set(files.map(file => file.path.trim()));
    const incompleteFindings = findings
      .filter(finding => isIncompleteVpcrFinding(finding, draftPaths))
      .map(finding => finding.title.trim() || this.i18n.t('vpcr.untitled'))
      .join(', ');
    const routesOk =
      !fileIssues.has('vpcr.validation.duplicatePath') &&
      !fileIssues.has('vpcr.validation.invalidFileExtension') &&
      !fileIssues.has('vpcr.validation.filesLimit');
    const contentOk =
      !fileIssues.has('vpcr.validation.fileContentRequired') &&
      !fileIssues.has('vpcr.validation.fileBytes') &&
      !fileIssues.has('vpcr.validation.fileLines');
    const changedOk = !readyIssues.has('vpcr.validation.fileChangeRequired');
    const incompleteOk = !readyIssues.has('vpcr.validation.findingIncomplete');
    const allChangedOk = files.length > 0 && files.every(file => isVpcrFileChanged(file));
    // The detail is only built for the rule that fails: a passing row never carries names.
    return [
      {
        key: 'vpcr.checklist.prTitle',
        ok: this.prTitle().trim() !== '',
        error: true,
        step: 'data' as const,
        detail: '',
      },
      {
        key: 'vpcr.checklist.prBranches',
        ok: head !== '' && base !== '' && head !== base,
        error: true,
        step: 'data' as const,
        detail: '',
      },
      {
        key: 'vpcr.validation.filesRequired',
        ok: !fileIssues.has('vpcr.validation.filesRequired'),
        error: true,
        step: 'data' as const,
        detail: '',
      },
      {
        key: 'vpcr.checklist.filePaths',
        ok: routesOk,
        error: true,
        step: 'data' as const,
        detail: routesOk
          ? ''
          : problemPaths(
              'vpcr.validation.duplicatePath',
              'vpcr.validation.invalidFileExtension',
              'vpcr.validation.filesLimit',
            ),
      },
      {
        key: 'vpcr.checklist.fileContent',
        ok: contentOk,
        error: true,
        step: 'data' as const,
        detail: contentOk
          ? ''
          : problemPaths(
              'vpcr.validation.fileContentRequired',
              'vpcr.validation.fileBytes',
              'vpcr.validation.fileLines',
            ),
      },
      {
        key: 'vpcr.validation.fileChangeRequired',
        ok: changedOk,
        error: true,
        step: 'data' as const,
        detail: changedOk ? '' : unchangedPaths,
      },
      {
        key: 'vpcr.validation.previewRequired',
        ok: !readyIssues.has('vpcr.validation.previewRequired'),
        error: true,
        step: 'data' as const,
        detail: '',
      },
      {
        key: 'vpcr.validation.findingIncomplete',
        ok: incompleteOk,
        error: true,
        step: 'findings' as const,
        detail: incompleteOk ? '' : incompleteFindings,
      },
      {
        key: 'vpcr.validation.findingRequired',
        ok: !readyIssues.has('vpcr.validation.findingRequired'),
        error: true,
        step: 'findings' as const,
        detail: '',
      },
      {
        key: 'vpcr.checklist.allFilesChanged',
        ok: allChangedOk,
        error: false,
        step: 'data' as const,
        detail: allChangedOk ? '' : unchangedPaths,
      },
      {
        key: 'vpcr.checklist.strongFinding',
        ok: findings.some(
          finding => finding.severity === 'BLOCKER' || finding.severity === 'MAJOR',
        ),
        error: false,
        step: 'findings' as const,
        detail: '',
      },
    ];
  });
  protected readonly publishErrors = computed(() =>
    this.publishChecks().filter(check => check.error && !check.ok),
  );
  protected readonly publishWarnings = computed(() =>
    this.publishChecks().filter(check => !check.error && !check.ok),
  );
  protected readonly publishOk = computed(
    () => this.publishErrors().length === 0 && this.publishWarnings().length === 0,
  );

  /**
   * Whether a diff of the current files is on its way: the content differs, nothing blocks the
   * fetch, and it has not landed yet. The empty states show while it is false.
   */
  protected readonly awaitingDiff = computed(() => {
    if (this.hasCurrentPreview()) return false;
    if (this.previewError()) return false;
    const files = this.files();
    if (!files.length) return false;
    if (this.prNumberInvalid()) return false;
    if (vpcrFileProblems(files, this.language()).length) return false;
    return files.some(file => isVpcrFileChanged(file));
  });

  /** Whether either side of the file carries text: there is something to compare. */
  protected hasFileContent(file: VpcrFileInput): boolean {
    return (file.originalContent ?? '').length > 0 || (file.modifiedContent ?? '').length > 0;
  }

  /** Whether both sides of the file are the same text: the diff of this file would be empty. */
  protected isFileUnchanged(file: VpcrFileInput): boolean {
    return !isVpcrFileChanged(file);
  }

  /** The diff of the file the editor shows, when it carries changes to review. */
  protected readonly selectedFileDiff = computed(() => {
    // While a refresh is on its way there is no current diff: showing the previous one would
    // read as if it belonged to the content now on screen.
    if (!this.hasCurrentPreview()) return null;
    const file = this.selectedFile();
    if (!file) return null;
    return (
      this.previewFiles().find(
        previewed => previewed.path === file.path && previewed.hunks.length > 0,
      ) ?? null
    );
  });

  /** The file the selected finding points at, when it is still in the draft. */
  protected readonly selectedFindingFile = computed(() => {
    const finding = this.selectedFinding();
    if (!finding) return null;
    return this.files().find(file => file.path === finding.filePath) ?? null;
  });

  /** The diff of the selected finding's file, the one its lines are anchored on. */
  protected readonly findingDiff = computed(() => {
    // Same rule as the file editor: the anchor composer never plants on a diff that is not current.
    if (!this.hasCurrentPreview()) return null;
    const file = this.selectedFindingFile();
    if (!file) return null;
    return (
      this.previewFiles().find(
        previewed => previewed.path === file.path && previewed.hunks.length > 0,
      ) ?? null
    );
  });

  /**
   * The inclusive range the anchor composer sends, built line by line: a click on an unselected
   * line grows the range, a click on a selected one shrinks it from that end — or clears it when
   * the line sits in the middle, because a range cannot split in two.
   */
  protected toggleAnchorLine(pick: VpcrDiffLinePick): void {
    const number = pick.newLine;
    if (number === null) return;
    const current = this.anchorSelection();
    if (current?.filePath !== pick.filePath) {
      this.anchorSelection.set({
        filePath: pick.filePath,
        side: 'NEW',
        startLine: number,
        endLine: number,
      });
      return;
    }
    if (number < current.startLine || number > current.endLine) {
      this.anchorSelection.set({
        ...current,
        startLine: Math.min(current.startLine, number),
        endLine: Math.max(current.endLine, number),
      });
      return;
    }
    if (current.startLine === current.endLine) {
      this.anchorSelection.set(null);
      return;
    }
    if (number === current.startLine) {
      this.anchorSelection.set({ ...current, startLine: current.startLine + 1 });
      return;
    }
    if (number === current.endLine) {
      this.anchorSelection.set({ ...current, endLine: current.endLine - 1 });
      return;
    }
    this.anchorSelection.set(null);
  }

  /** The range a drag selected: exact, from the pressed line to the hovered one. */
  protected setAnchorRange(range: {
    readonly filePath: string;
    readonly startLine: number;
    readonly endLine: number;
  }): void {
    this.anchorSelection.set({
      filePath: range.filePath,
      side: 'NEW',
      startLine: range.startLine,
      endLine: range.endLine,
    });
  }

  readonly prStateOptions = computed<GenericSelectOption[]>(() =>
    VPCR_PR_STATES.map(state => ({
      value: state,
      label: this.i18n.t(`vpcr.prState.${state}`),
    })),
  );
  readonly severityOptions = computed<GenericSelectOption[]>(() =>
    VPCR_SEVERITIES.map(severity => ({
      value: severity,
      label: this.i18n.t(vpcrSeverityLabelKey(severity)),
    })),
  );
  readonly fileOptions = computed<GenericSelectOption[]>(() =>
    this.files().map(file => ({ value: file.path, label: file.path })),
  );
  /**
   * The warnings of the preview as translation keys. The backend reports conditions, not text
   * to show: the screen never renders what the backend wrote.
   */
  readonly previewWarningKeys = computed(() =>
    this.previewWarnings().map(
      warning => PREVIEW_WARNING_KEYS[warning] ?? 'vpcr.authoring.warningUnknown',
    ),
  );

  constructor() {
    // The single-file editor follows the list: a shorter draft keeps the selection in range.
    effect(() => {
      const last = this.files().length - 1;
      if (this.selectedFileIndex() > last) this.selectedFileIndex.set(Math.max(last, 0));
    });
    // The diff belongs to the files: a change of any other field keeps it current. A change of
    // the content invalidates it at once and schedules the fetch that lands once typing pauses.
    effect(() => {
      const files = this.files();
      const canWrite = this.canWrite();
      const language = this.language();
      this.hasCurrentPreview.set(false);
      this.anchorSelection.set(null);
      if (!files.length) {
        this.previewFiles.set([]);
        this.previewWarnings.set([]);
        return;
      }
      if (!canWrite) return;
      if (vpcrFileProblems(files, language).length) {
        // No valid diff to fetch: the file warnings say why; it returns once they are fixed.
        this.clearPreview();
        return;
      }
      this.previewTrigger.next();
    });
    // The PR number is data of the review, not of the diff: an invalid one hides the diff without a
    // request, and the diff comes back when the number is valid again. Only the change of validity
    // moves it, so typing a valid number never fetches the diff again.
    effect(() => {
      const invalid = this.prNumberInvalid();
      untracked(() => {
        const wasInvalid = this.previewPrNumberWasInvalid;
        this.previewPrNumberWasInvalid = invalid;
        if (invalid === wasInvalid) return;
        if (invalid) {
          this.clearPreview();
          return;
        }
        // From invalid to valid: the content is unchanged but its diff is still waiting.
        if (this.files().length) this.previewTrigger.next();
      });
    });
    // One fetch at a time: a new change cancels the one in flight, so the last content wins and
    // an answer can never land over a newer one. A failed fetch empties the state, never the stream.
    this.previewTrigger
      .pipe(
        debounceTime(PREVIEW_DEBOUNCE_MS),
        switchMap(() => {
          if (this.prNumberInvalid()) {
            // An invalid number never travels: the diff waits for a valid one.
            this.clearPreview();
            return EMPTY;
          }
          // A new attempt is under way: the panel waits instead of showing the previous failure.
          this.previewError.set(null);
          return this.authoringService.preview(this.challengeId(), this.request()).pipe(
            catchError((error: unknown) => {
              this.previewFailure(error);
              return EMPTY;
            }),
          );
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(response => this.applyPreview(response));
    effect(() => {
      const challengeId = this.challengeId();
      const response = this.authoring.value();
      if (this.formChallengeId !== challengeId) {
        // Another challenge: the edits on screen belong to the previous one, so the
        // form starts empty and takes the content of the challenge now opened.
        this.formChallengeId = challengeId;
        this.pendingAdoption = true;
        this.resetForm();
      }
      if (!response || this.authoring.isLoading()) return;
      if (this.conflictOpen()) {
        // The conflict waits for the author: the stale version stays, so a save cannot
        // overwrite the other author's work without the author asking for it.
        return;
      }
      if (this.pendingAdoption) {
        this.pendingAdoption = false;
        this.adopt(response, true);
        return;
      }
      // A later reload (after a save or a conflict) must not overwrite the local
      // edits: only the version metadata is refreshed, the form is left alone.
      this.adopt(response, false);
    });

    effect(() => {
      const key = this.authoringDraftKey();
      const response = this.authoring.value();
      if (response?.status === 'READY') {
        // Published: there is nothing left for the local draft to protect.
        if (this.loadedDraftKey && !clearVpcrAuthoringDraft(this.loadedDraftKey)) {
          this.localDraftMessage.set('vpcr.localDraft.storageError');
        }
        this.loadedDraftKey = null;
        this.checkedDraftKey.set(null);
        return;
      }
      if (!response && !this.settledEmpty()) {
        // The first read is still running, or it failed. A failed read must not throw the local
        // draft away: it is the only copy of the edits still on screen, and the form stays
        // blocked until the retry answers.
        return;
      }
      if (this.checkedDraftKey() === key) return;
      this.checkedDraftKey.set(key);
      this.loadedDraftKey = key;

      const result = readVpcrAuthoringDraft(key);
      if (result.kind === 'draft') {
        if (result.value.contentVersionId !== (response?.contentVersionId ?? null)) {
          // It can never be restored for this version, so it is dropped instead of staying in
          // the storage under a key nobody reads again.
          clearVpcrAuthoringDraft(key);
          this.localDraftMessage.set('vpcr.localDraft.invalid');
          return;
        }
        this.pendingLocalDraft.set(result.value);
      } else if (result.kind === 'invalid') {
        this.localDraftMessage.set('vpcr.localDraft.invalid');
      } else if (result.kind === 'unavailable') {
        this.localDraftMessage.set('vpcr.localDraft.storageError');
      }
    });

    effect(onCleanup => {
      const key = this.authoringDraftKey();
      // Only what the author changed is worth a local copy: writing the state as it arrived
      // would offer a "local draft" on the next visit for edits that never happened, and would
      // bring back the draft right after it was discarded.
      if (!key || this.checkedDraftKey() !== key || this.pendingLocalDraft() || !this.dirty())
        return;

      const draft = this.currentLocalDraft();
      const timeout = setTimeout(() => {
        if (saveVpcrAuthoringDraft(key, draft)) {
          this.localDraftMessage.set(null);
          this.localDraftState.set('saved');
        } else {
          this.localDraftMessage.set('vpcr.localDraft.storageError');
          this.localDraftState.set('idle');
        }
      }, 1000);
      onCleanup(() => clearTimeout(timeout));
    });
  }

  protected setConventions(value: string): void {
    this.conventionsText.set(value);
    this.touch();
  }

  protected setPrNumber(value: string): void {
    this.prNumber.set(value);
    this.touch();
  }

  protected setPrTitle(value: string): void {
    this.prTitle.set(value);
    this.touch();
  }

  protected setPrDescription(value: string): void {
    this.prDescription.set(value);
    this.touch();
  }

  protected setPrAuthor(value: string): void {
    this.prAuthor.set(value);
    this.touch();
  }

  protected setPrState(value: string): void {
    if (isVpcrPrState(value)) {
      this.prState.set(value);
      this.touch();
    }
  }

  protected setHeadBranch(value: string): void {
    this.headBranch.set(value);
    this.touch();
  }

  protected setBaseBranch(value: string): void {
    this.baseBranch.set(value);
    this.touch();
  }

  protected updateFilePath(index: number, value: string): void {
    this.files.update(files => {
      const next = [...files];
      next[index] = { ...next[index], path: value };
      return next;
    });
    this.touch();
    // The file rules on screen as the path is typed: extension against the challenge language.
    this.reportFileProblems();
  }

  protected updateFileOriginal(index: number, value: string): void {
    this.files.update(files => {
      const next = [...files];
      next[index] = { ...next[index], originalContent: value || null };
      return next;
    });
    this.touch();
  }

  protected updateFileModified(index: number, value: string): void {
    this.files.update(files => {
      const next = [...files];
      next[index] = { ...next[index], modifiedContent: value || null };
      return next;
    });
    this.touch();
  }

  protected addFile(): void {
    const directory = this.language() === 'JAVA' ? 'src/main/java/' : 'src/';
    const extension = VPCR_LANGUAGE_EXTENSIONS[this.language()][0] ?? '.txt';
    const used = new Set(this.files().map(file => file.path));
    let index = this.files().length + 1;
    let path = `${directory}Example${index}${extension}`;
    while (used.has(path)) {
      index += 1;
      path = `${directory}Example${index}${extension}`;
    }
    this.files.update(files => [...files, { path, originalContent: '', modifiedContent: '' }]);
    this.touch();
    this.reportFileProblems();
  }

  /** The file rules on screen as soon as the files or the language change. */
  private reportFileProblems(): void {
    const problems = vpcrFileProblems(this.files(), this.language());
    if (problems.length) this.showProblems(problems.map(problem => problem.message));
  }

  protected removeFile(index: number): void {
    const removed = this.files()[index];
    this.files.update(files => files.filter((_, i) => i !== index));
    if (removed) {
      const path = removed.path.trim();
      // The findings of a removed file go with it: one that points at a file no longer in the
      // draft can never be completed, and the publication would only fail later.
      this.findings.update(findings =>
        findings.filter(finding => finding.filePath.trim() !== path),
      );
      if (this.anchorFindingId() && !this.findings().some(f => f.id === this.anchorFindingId())) {
        this.anchorFindingId.set('');
      }
    }
    if (this.selectedFileIndex() >= this.files().length) {
      this.selectedFileIndex.set(Math.max(this.files().length - 1, 0));
    }
    this.touch();
  }

  protected fileWarning(file: VpcrFileInput): string | null {
    const original = file.originalContent ?? '';
    const modified = file.modifiedContent ?? '';
    if (original === modified && original.length > 0) {
      // A key, not the translated sentence: the template pipes it through `t`.
      return 'vpcr.validation.fileNoChange';
    }
    return null;
  }

  protected updateFinding(index: number, patch: Partial<VpcrExpectedFindingDraft>): void {
    this.findings.update(findings => {
      const next = [...findings];
      next[index] = { ...next[index], ...patch };
      return next;
    });
    this.touch();
  }

  protected updateFindingSeverity(index: number, value: string): void {
    if (isVpcrSeverity(value)) {
      this.findings.update(findings => {
        const next = [...findings];
        next[index] = { ...next[index], severity: value };
        return next;
      });
      this.touch();
    }
  }

  protected removeFinding(index: number): void {
    const removedId = this.findings()[index]?.id;
    this.findings.update(findings => findings.filter((_, i) => i !== index));
    if (removedId !== undefined && this.anchorFindingId() === removedId) {
      // The anchor composer must not keep pointing at a finding that is gone, nor at its range.
      this.anchorFindingId.set('');
      this.anchorSelection.set(null);
    }
    this.touch();
  }

  protected loadExample(): void {
    const sampleFiles = SAMPLE_FILES_BY_LANGUAGE[this.language()];
    // Never the challenge identity (title, statement): it belongs to the creation screen, and
    // the example only fills the content this screen authors.
    this.conventionsText.set(this.i18n.t('vpcr.authoring.exampleConventions'));
    this.prTitle.set(this.i18n.t('vpcr.authoring.examplePrTitle'));
    this.prDescription.set(this.i18n.t('vpcr.authoring.examplePrDescription'));
    this.prState.set('OPEN');
    this.headBranch.set('feature/discount-policy');
    this.baseBranch.set('develop');
    this.files.set(sampleFiles);
    this.findings.set([
      {
        id: generateUuidV4(),
        title: this.i18n.t('vpcr.authoring.exampleFinding1Title'),
        severity: 'MAJOR',
        filePath: sampleFiles[1].path,
        explanation: this.i18n.t('vpcr.authoring.exampleFinding1Explanation'),
        anchors: [],
      },
      {
        id: generateUuidV4(),
        title: this.i18n.t('vpcr.authoring.exampleFinding2Title'),
        severity: 'SUGGESTION',
        filePath: sampleFiles[2].path,
        explanation: this.i18n.t('vpcr.authoring.exampleFinding2Explanation'),
        anchors: [],
      },
    ]);
    this.previewFiles.set([]);
    this.previewWarnings.set([]);
    this.hasCurrentPreview.set(false);
    // The example brings findings of its own: the anchor composer starts over with them.
    this.anchorFindingId.set('');
    this.anchorSelection.set(null);
    this.selectedFileIndex.set(0);
    this.selectedFindingId.set(null);
    this.findingPickerOpen.set(false);
    this.markDirty();
  }

  /**
   * Fetches and shows the structured preview right away. The screen schedules the same fetch by
   * itself a moment after the files change; this entry exists for that pipeline's sibling, the
   * specs. Quiet on purpose: the file problems belong to the file warnings and to the publish
   * step, never to a background refresh.
   */
  protected preview(): void {
    this.previewError.set(null);
    this.authoringService
      .preview(this.challengeId(), this.request())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: response => this.applyPreview(response),
        error: (error: unknown) => this.previewFailure(error),
      });
  }

  /** Asks for the diff again after a failure: the pipeline clears the message when it starts. */
  protected retryPreview(): void {
    this.previewTrigger.next();
  }

  /** The preview of the current content is on screen. */
  private applyPreview(response: VpcrReviewChallengePreviewResponse): void {
    this.previewFiles.set(response.files);
    this.previewWarnings.set(response.warnings);
    this.hasCurrentPreview.set(true);
    this.previewError.set(null);
    this.anchorSelection.set(null);
  }

  /** Empties the diff state: there is no current preview to show. */
  private clearPreview(): void {
    this.previewFiles.set([]);
    this.previewWarnings.set([]);
    this.hasCurrentPreview.set(false);
    this.previewError.set(null);
  }

  /**
   * The fetch failed: the request is quiet (`inlineErrors()`), so this section is where the
   * failure is told — the agreed sentence of `vpcr.errors.preview`, resolved like every other
   * failure — and the retry takes over from there.
   */
  private previewFailure(error: unknown): void {
    this.clearPreview();
    this.previewError.set(this.describeError(error, 'vpcr.errors.preview'));
  }

  protected attachAnchor(): void {
    const selection = this.anchorSelection();
    const findingId = this.anchorFindingId();
    if (this.attaching()) return;
    if (!selection || !findingId) {
      this.showProblems(['vpcr.validation.anchorRequired']);
      return;
    }
    const finding = this.findings().find(item => item.id === findingId);
    if (!finding) {
      this.showProblems(['vpcr.validation.anchorRequired']);
      return;
    }
    if (finding.filePath !== selection.filePath) {
      this.showProblems(['vpcr.validation.anchorFileRequired']);
      return;
    }
    this.attaching.set(true);
    this.authoringService
      .anchorPreview(this.challengeId(), {
        content: this.request(),
        anchor: {
          filePath: selection.filePath,
          side: selection.side,
          startLine: selection.startLine,
          endLine: selection.endLine,
        },
      })
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.attaching.set(false)),
      )
      .subscribe({
        next: response => {
          if (!response.valid || !response.fingerprint) {
            this.showProblems(['vpcr.errors.anchor']);
            return;
          }
          if (!this.findings().some(item => item.id === findingId)) {
            // The finding was removed while the preview was in flight: there is nothing to
            // attach to, and saying so beats a success nobody can see.
            this.showProblems(['vpcr.validation.anchorRequired']);
            return;
          }
          const anchor = {
            side: selection.side,
            startLine: selection.startLine,
            endLine: selection.endLine,
            diffHash: response.diffHash,
            fingerprint: response.fingerprint,
          };
          this.findings.update(findings =>
            findings.map(item => {
              if (item.id !== findingId) return item;
              const duplicate = item.anchors.some(
                current =>
                  current.side === anchor.side &&
                  current.startLine === anchor.startLine &&
                  current.endLine === anchor.endLine,
              );
              return duplicate ? item : { ...item, anchors: [...item.anchors, anchor] };
            }),
          );
          this.anchorSelection.set(null);
          this.markDirty();
          this.showMessage('vpcr.authoring.anchorAdded', 'success');
        },
        error: (error: unknown) => this.showError(error, 'vpcr.errors.anchor'),
      });
  }

  protected saveDraft(): void {
    if (!this.canWrite() || this.saving()) return;
    if (this.prNumberInvalid()) {
      this.showProblems(['vpcr.validation.prNumberInvalid']);
      return;
    }
    const problems = vpcrFileProblems(this.files(), this.language());
    if (problems.length) {
      this.showProblems(problems.map(problem => problem.message));
      return;
    }
    this.saving.set(true);
    this.problemKeys.set([]);
    const sentRevision = this.editRevision;
    this.authoringService
      .saveDraft(this.challengeId(), this.request())
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.saving.set(false)),
      )
      .subscribe({
        next: response => {
          const editedWhileSaving = this.editRevision !== sentRevision;
          this.adopt(response, false);
          this.dirty.set(editedWhileSaving);
          if (editedWhileSaving) {
            // The edits made while the request was in flight are not in the answer: the local
            // draft stays the only copy, so it is kept and the form remains unsaved.
            this.localDraftState.set('saving');
          } else {
            this.clearLocalDrafts(response.contentVersionId ?? null);
          }
          this.showMessage('vpcr.authoring.draftSaved', 'success');
          reloadAfterWrite(this.authoring, this.injector);
        },
        error: (error: unknown) => {
          if (httpStatusOf(error) === 409) {
            // The version that arrived is shown before anything is overwritten: the local
            // edits keep the stale version, so a save cannot overwrite the other author's
            // work without the author asking for it.
            this.conflictOpen.set(true);
            reloadAfterWrite(this.authoring, this.injector);
            this.showMessage('vpcr.errors.conflict', 'danger');
            return;
          }
          this.showError(error, 'vpcr.errors.save');
        },
      });
  }

  protected markReady(): void {
    if (!this.canWrite() || this.markingReady() || this.saving()) return;
    if (this.prNumberInvalid()) {
      this.showProblems(['vpcr.validation.prNumberInvalid']);
      return;
    }
    // The PR title and its two distinct branches are the data of the review itself; the author
    // and the number stay optional. Whether the challenge identity (title, statement) is complete
    // is the service's answer, not this screen's: it is authored on the creation screen.
    const required: string[] = [];
    if (!this.prTitle().trim()) required.push('vpcr.checklist.prTitle');
    const head = this.headBranch().trim();
    const base = this.baseBranch().trim();
    if (!head || !base || head === base) required.push('vpcr.checklist.prBranches');
    if (required.length) {
      this.showProblems(required);
      return;
    }
    const problems = vpcrReadyProblems(
      this.files(),
      this.findings(),
      this.hasCurrentPreview(),
      this.language(),
    );
    if (problems.length) {
      this.showProblems(problems);
      return;
    }
    // Unpublished edits are only on the screen: save them first and publish
    // the saved draft, otherwise the published version would be the stale one.
    if (!this.authoring.hasValue() || this.dirty()) {
      this.saveDraftForReady();
      return;
    }
    this.publishReady();
  }

  private saveDraftForReady(): void {
    this.saving.set(true);
    this.problemKeys.set([]);
    const sentRevision = this.editRevision;
    this.authoringService
      .saveDraft(this.challengeId(), this.request())
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.saving.set(false)),
      )
      .subscribe({
        next: response => {
          const editedWhileSaving = this.editRevision !== sentRevision;
          this.adopt(response, false);
          this.dirty.set(editedWhileSaving);
          if (editedWhileSaving) {
            // Publishing now would drop what was typed while saving: keep it unsaved and let
            // the author publish again once the new edits are in.
            this.localDraftState.set('saving');
            this.showMessage('vpcr.authoring.readyAfterSave', 'warning');
            return;
          }
          this.clearLocalDrafts(response.contentVersionId ?? null);
          this.publishReady();
        },
        error: (error: unknown) => {
          if (httpStatusOf(error) === 409) {
            // The version that arrived is shown before anything is overwritten: the local
            // edits keep the stale version, so a save cannot overwrite the other author's
            // work without the author asking for it.
            this.conflictOpen.set(true);
            reloadAfterWrite(this.authoring, this.injector);
            this.showMessage('vpcr.errors.conflict', 'danger');
            return;
          }
          this.showError(error, 'vpcr.errors.save');
        },
      });
  }

  private publishReady(): void {
    this.markingReady.set(true);
    this.problemKeys.set([]);
    const sentRevision = this.editRevision;
    this.authoringService
      .markReady(this.challengeId())
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.markingReady.set(false)),
      )
      .subscribe({
        next: response => {
          const editedWhilePublishing = this.editRevision !== sentRevision;
          this.adopt(response, false);
          this.dirty.set(editedWhilePublishing);
          if (!editedWhilePublishing) {
            this.clearLocalDrafts(response.contentVersionId ?? null);
          }
          this.showMessage('vpcr.authoring.published', 'success');
          // The badge and the READY branch of the local draft read the authoring aggregate:
          // without this read the header stayed on DRAFT and the autosave came back.
          reloadAfterWrite(this.authoring, this.injector);
        },
        error: (error: unknown) => this.showError(error, 'vpcr.errors.ready'),
      });
  }

  protected reload(): void {
    this.authoring.reload();
  }

  canLeave(): boolean {
    // A save or a publish in flight is work the screen still owns: leaving with it running
    // loses the answer, so the confirmation asks first, as it does for unsaved edits.
    return !this.dirty() && !this.saving() && !this.markingReady();
  }

  protected restoreLocalDraft(): void {
    const draft: VpcrAuthoringDraft | null = this.pendingLocalDraft();
    if (!draft) return;
    this.title.set(draft.title);
    this.statement.set(draft.statement);
    this.language.set(draft.language ?? DEFAULT_VPCR_LANGUAGE);
    this.unsupportedLanguage.set(null);
    this.conventionsText.set(draft.conventionsText);
    this.prNumber.set(draft.prNumber);
    this.prTitle.set(draft.prTitle);
    this.prDescription.set(draft.prDescription);
    this.prAuthor.set(draft.prAuthor);
    this.prState.set(draft.prState);
    this.headBranch.set(draft.headBranch);
    this.baseBranch.set(draft.baseBranch);
    this.files.set(draft.files);
    this.findings.set(draft.findings);
    this.anchorFindingId.set(draft.activeFindingId);
    // The composer plants on the modified side only: a draft written before that change may
    // carry the removed OLD side, whose numbers would not match the lines of the current diff.
    const savedSelection = draft.anchorSelection;
    this.anchorSide.set('NEW');
    this.anchorSelection.set(savedSelection?.side === 'NEW' ? savedSelection : null);
    this.pendingLocalDraft.set(null);
    this.markDirty();
  }

  protected discardLocalDraft(): void {
    if (this.loadedDraftKey && !clearVpcrAuthoringDraft(this.loadedDraftKey)) {
      this.localDraftMessage.set('vpcr.localDraft.storageError');
      return;
    }
    this.pendingLocalDraft.set(null);
    this.localDraftMessage.set(null);
  }

  private touch(): void {
    this.markDirty();
  }

  private markDirty(): void {
    this.editRevision += 1;
    this.dirty.set(true);
    this.localDraftState.set('saving');
    this.message.set(null);
    this.problemKeys.set([]);
  }

  /** The PR number as the backend accepts it: a whole positive number, or nothing at all. */
  private prNumberValue(): number | null {
    const raw = this.prNumber().trim();
    if (!raw) return null;
    const value = Number(raw);
    return Number.isInteger(value) && value > 0 ? value : null;
  }

  /**
   * A PR number that is not a whole positive number: it would travel as null or as a 400. It is a
   * computed so the diff only reacts to the change of validity, never to every digit typed.
   */
  private readonly prNumberInvalid = computed(
    () => this.prNumber().trim() !== '' && this.prNumberValue() === null,
  );

  private request(): VpcrReviewChallengeRequest {
    return {
      title: this.title().trim() || null,
      statement: this.statement().trim() || null,
      pullRequest: {
        number: this.prNumberValue(),
        title: this.prTitle().trim() || null,
        description: this.prDescription().trim() || null,
        author: this.prAuthor().trim() || null,
        state: this.prState(),
        headBranch: this.headBranch().trim() || null,
        baseBranch: this.baseBranch().trim() || null,
      },
      conventions: this.conventionsText()
        .split('\n')
        .map(line => line.trim())
        .filter(Boolean),
      language: this.language(),
      lockVersion: this.lockVersion(),
      files: this.files().map(file => ({
        ...file,
        path: file.path.trim(),
      })),
      expectedFindings: this.findings().map(finding => ({
        title: finding.title.trim(),
        severity: finding.severity,
        filePath: finding.filePath.trim(),
        anchors: finding.anchors,
        explanation: finding.explanation.trim() || null,
      })),
    };
  }

  private currentLocalDraft(): VpcrAuthoringDraft {
    const selectedFinding = this.findings().find(finding => finding.id === this.anchorFindingId());
    const selection = this.anchorSelection();
    return {
      schemaVersion: 1,
      contentVersionId: this.authoring.hasValue()
        ? (this.authoring.value()?.contentVersionId ?? null)
        : null,
      title: this.title(),
      statement: this.statement(),
      language: this.language(),
      conventionsText: this.conventionsText(),
      prNumber: this.prNumber(),
      prTitle: this.prTitle(),
      prDescription: this.prDescription(),
      prAuthor: this.prAuthor(),
      prState: this.prState(),
      headBranch: this.headBranch(),
      baseBranch: this.baseBranch(),
      files: this.files(),
      findings: this.findings(),
      activeFile: selection?.filePath ?? selectedFinding?.filePath ?? '',
      activeFindingId: this.anchorFindingId(),
      anchorSide: this.anchorSide(),
      anchorSelection: selection,
      updatedAt: new Date().toISOString(),
    };
  }

  /**
   * Takes the version that arrived while the author was editing: the local edits give way
   * to it, and nothing was overwritten without the author asking for it.
   */
  protected takeIncomingVersion(): void {
    const response = this.authoring.value();
    if (!response) return;
    this.adopt(response, true);
    this.conflictOpen.set(false);
    this.showMessage('vpcr.errors.conflictResolved', 'info');
  }

  /**
   * Clears everything that belonged to the challenge that was open before: its edits, its
   * preview, its local draft and its messages. The content of the new challenge arrives with
   * the next response, adopted over this empty form.
   */
  private resetForm(): void {
    this.files.set([]);
    this.findings.set([]);
    this.previewFiles.set([]);
    this.previewWarnings.set([]);
    this.hasCurrentPreview.set(false);
    this.anchorSelection.set(null);
    this.anchorFindingId.set('');
    this.anchorSide.set('NEW');
    this.problemKeys.set([]);
    this.message.set(null);
    this.messageTone.set('info');
    this.dirty.set(false);
    this.editRevision = 0;
    this.pendingLocalDraft.set(null);
    this.localDraftMessage.set(null);
    this.localDraftState.set('idle');
    this.loadedDraftKey = null;
    this.checkedDraftKey.set(null);
  }

  private adopt(response: VpcrReviewChallengeAuthoringResponse, overwrite: boolean): void {
    this.lockVersion.set(response.lockVersion);
    this.versionNumber.set(response.versionNumber);
    this.contentHash.set(response.contentHash);
    if (response.language === null || response.language === undefined) {
      this.language.set(DEFAULT_VPCR_LANGUAGE);
      this.unsupportedLanguage.set(null);
    } else if (isVpcrLanguage(response.language)) {
      this.language.set(response.language);
      this.unsupportedLanguage.set(null);
    } else {
      this.language.set(DEFAULT_VPCR_LANGUAGE);
      this.unsupportedLanguage.set(response.language);
    }
    if (!overwrite) return;
    this.title.set(response.title ?? '');
    this.statement.set(response.statement ?? '');
    this.conventionsText.set(response.conventions.join('\n'));
    this.prNumber.set(
      response.pullRequest?.number === null || response.pullRequest?.number === undefined
        ? ''
        : String(response.pullRequest.number),
    );
    this.prTitle.set(response.pullRequest?.title ?? '');
    this.prDescription.set(response.pullRequest?.description ?? '');
    this.prAuthor.set(response.pullRequest?.author ?? '');
    this.prState.set(response.pullRequest?.state ?? 'OPEN');
    this.headBranch.set(response.pullRequest?.headBranch ?? '');
    this.baseBranch.set(response.pullRequest?.baseBranch ?? '');
    this.files.set(response.files);
    this.findings.set(
      response.expectedFindings.map(finding => ({
        id: generateUuidV4(),
        title: finding.title ?? '',
        severity: finding.severity ?? 'MAJOR',
        filePath: finding.filePath ?? '',
        explanation: finding.explanation ?? '',
        anchors: finding.anchors
          .filter(
            anchor =>
              anchor.side !== null &&
              anchor.startLine !== null &&
              anchor.endLine !== null &&
              anchor.diffHash !== null &&
              anchor.fingerprint !== null &&
              // A stale anchor no longer matches the content: adopting it would offer the author
              // an anchor the service refuses on the next save.
              anchor.stale !== true,
          )
          .map(anchor => ({
            side: anchor.side!,
            startLine: anchor.startLine!,
            endLine: anchor.endLine!,
            diffHash: anchor.diffHash!,
            fingerprint: anchor.fingerprint!,
          })),
      })),
    );
    this.dirty.set(false);
  }

  private clearLocalDrafts(contentVersionId: string | null): void {
    const keys = new Set([
      this.loadedDraftKey,
      this.authoringDraftKey(),
      vpcrAuthoringDraftKey(this.challengeId(), contentVersionId),
    ]);
    let cleared = true;
    for (const key of keys) {
      if (key && !clearVpcrAuthoringDraft(key)) cleared = false;
    }
    this.pendingLocalDraft.set(null);
    this.localDraftState.set('idle');
    this.localDraftMessage.set(cleared ? null : 'vpcr.localDraft.storageError');
    const nextKey = vpcrAuthoringDraftKey(this.challengeId(), contentVersionId);
    this.loadedDraftKey = nextKey;
    this.checkedDraftKey.set(nextKey);
  }

  private showMessage(key: string, tone: 'info' | 'success' | 'warning' | 'danger'): void {
    this.message.set(this.i18n.t(key));
    this.messageTone.set(tone);
  }

  private showProblems(keys: readonly string[]): void {
    this.problemKeys.set([...new Set(keys)]);
    this.message.set(this.i18n.t('vpcr.authoring.fixProblems'));
    this.messageTone.set('danger');
  }

  private showError(error: unknown, fallbackKey: string): void {
    this.message.set(this.describeError(error, fallbackKey));
    this.messageTone.set('danger');
  }

  /**
   * The agreed text of the failure: the VPCR codes first, and the translated message the error
   * already carries otherwise, which words a validation refusal with the dictionaries' own
   * sentences instead of a generic "check the fields".
   */
  private describeError(error: unknown, fallbackKey: string): string {
    const key = vpcrErrorKey(error, fallbackKey);
    if (key !== fallbackKey) return this.i18n.t(key);
    if (error instanceof ApiError && error.message) return error.message;
    return this.i18n.t(fallbackKey);
  }
}
