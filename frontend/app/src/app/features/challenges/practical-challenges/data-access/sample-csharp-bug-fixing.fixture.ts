import { WorkspaceFileDto } from './practical-challenges.models';
import { csharpScaffoldedFile, replaceCsharpFiles } from './sample-csharp-scaffold';
import { sampleLines } from './sample-java-scaffold';

/** File the editor opens after the C# bug-fixing sample is loaded: the one that holds the deliberate defect. */
export const CSHARP_BUG_FIXING_SAMPLE_MAIN_PATH = 'src/Exercise/Shipping.cs';

/** Fully qualified names of the hidden classes, as `tests/grading.yml` selects them. */
const BOUNDARY_CLASS = 'Exercise.Hidden.ShippingBoundaryTests';
const RULES_CLASS = 'Exercise.Hidden.ShippingRulesTests';

/**
 * Prepared C# bug-fixing sample (shipping cost in integer cents) for the "load sample" action. It is the same
 * exercise as the Java and TypeScript ones: the starter compiles and passes its visible tests, but its comparison at
 * the free-shipping threshold is wrong, so the private boundary tests fail on it while the private rules tests pass,
 * which is what a bug-fixing baseline needs to be valid.
 *
 * The layout is the one of the C# base template: the student edits `src/Exercise/`, the visible tests live in
 * `visible/` and the private ones in `tests/hidden/`. Every test is a plain `[TestMethod]`: a parameterized case
 * shares one identifier with its siblings, which bug fixing does not support yet. The reference fix is
 * intentionally not part of it. Every call returns fresh objects.
 *
 * @param readme assignment text for the student, already translated: it is user-facing copy, so it lives in the
 *        i18n dictionaries (`practicalAuthoringV2.loadSample.csharpBugFixingReadme`) and not in this file
 */
export function buildCsharpBugFixingSample(readme: string): readonly WorkspaceFileDto[] {
  return [
    { path: 'README.md', content: readme },
    {
      path: 'src/Exercise/Exercise.csproj',
      content: csharpScaffoldedFile('src/Exercise/Exercise.csproj'),
    },
    {
      path: CSHARP_BUG_FIXING_SAMPLE_MAIN_PATH,
      content: sampleLines(
        'namespace Exercise;',
        '',
        '// Computes the shipping cost of a cart in integer cents, so no rounding is involved.',
        'public static class Shipping',
        '{',
        '    // Standard shipping fee, in cents.',
        '    private const int StandardFeeCents = 799;',
        '',
        '    // Surcharge of the express service, in cents. It is charged on every express order.',
        '    private const int ExpressSurchargeCents = 1500;',
        '',
        '    // Cart total from which the standard fee is waived, in cents.',
        '    private const int FreeShippingThresholdCents = 5000;',
        '',
        '    // Whether the cart total waives the standard fee.',
        '    public static bool QualifiesForFreeShipping(int cartTotalCents) =>',
        '        cartTotalCents > FreeShippingThresholdCents;',
        '',
        '    // Returns what the customer pays for shipping. A negative total is rejected.',
        '    public static int ShippingCostCents(int cartTotalCents, bool express)',
        '    {',
        '        if (cartTotalCents < 0)',
        '        {',
        '            throw new ArgumentOutOfRangeException(',
        '                nameof(cartTotalCents), "The cart total cannot be negative");',
        '        }',
        '        var standard = QualifiesForFreeShipping(cartTotalCents) ? 0 : StandardFeeCents;',
        '        return express ? standard + ExpressSurchargeCents : standard;',
        '    }',
        '}',
      ),
    },
    {
      path: 'visible/VisibleTests.csproj',
      content: csharpScaffoldedFile('visible/VisibleTests.csproj'),
    },
    {
      path: 'visible/ShippingTests.cs',
      content: sampleLines(
        'using Microsoft.VisualStudio.TestTools.UnitTesting;',
        '',
        '[assembly: DoNotParallelize]',
        '',
        'namespace Exercise.Visible;',
        '',
        '[TestClass]',
        'public sealed class ShippingTests',
        '{',
        '    [TestMethod]',
        '    public void ASmallCartPaysTheStandardFee() =>',
        '        Assert.AreEqual(799, Shipping.ShippingCostCents(1999, false));',
        '',
        '    [TestMethod]',
        '    public void ALargeCartShipsForFree() =>',
        '        Assert.AreEqual(0, Shipping.ShippingCostCents(12000, false));',
        '}',
      ),
    },
    {
      path: 'tests/hidden/HiddenTests.csproj',
      content: csharpScaffoldedFile('tests/hidden/HiddenTests.csproj'),
    },
    {
      path: 'tests/grading.yml',
      content: sampleLines(
        'schemaVersion: 1',
        'profile: dotnet10-mstest',
        'limits:',
        '  timeoutSec: 60',
        '  memoryMb: 1024',
        'suites:',
        '  - id: boundary',
        '    name: "Free shipping threshold"',
        '    points: 40',
        '    scoring: all_or_nothing',
        '    select:',
        '      classes:',
        `        - ${BOUNDARY_CLASS}`,
        '',
        '  - id: rules',
        '    name: "Shipping rules"',
        '    points: 60',
        '    scoring: proportional',
        '    select:',
        '      classes:',
        `        - ${RULES_CLASS}`,
      ),
    },
    {
      path: 'tests/hidden/ShippingBoundaryTests.cs',
      content: sampleLines(
        'using Microsoft.VisualStudio.TestTools.UnitTesting;',
        '',
        '[assembly: DoNotParallelize]',
        '',
        'namespace Exercise.Hidden;',
        '',
        '[TestClass]',
        'public sealed class ShippingBoundaryTests',
        '{',
        '    [TestMethod]',
        '    public void ACartExactlyAtTheThresholdShipsForFree() =>',
        '        Assert.AreEqual(0, Shipping.ShippingCostCents(5000, false));',
        '',
        '    [TestMethod]',
        '    public void ExpressAtTheThresholdPaysOnlyTheSurcharge() =>',
        '        Assert.AreEqual(1500, Shipping.ShippingCostCents(5000, true));',
        '',
        '    [TestMethod]',
        '    public void OneCentBelowTheThresholdStillPaysTheStandardFee() =>',
        '        Assert.AreEqual(799, Shipping.ShippingCostCents(4999, false));',
        '}',
      ),
    },
    {
      path: 'tests/hidden/ShippingRulesTests.cs',
      content: sampleLines(
        'using Microsoft.VisualStudio.TestTools.UnitTesting;',
        '',
        'namespace Exercise.Hidden;',
        '',
        '[TestClass]',
        'public sealed class ShippingRulesTests',
        '{',
        '    [TestMethod]',
        '    public void ExpressAddsTheSurchargeToTheStandardFee() =>',
        '        Assert.AreEqual(2299, Shipping.ShippingCostCents(1000, true));',
        '',
        '    [TestMethod]',
        '    public void ExpressOnALargeCartPaysOnlyTheSurcharge() =>',
        '        Assert.AreEqual(1500, Shipping.ShippingCostCents(9000, true));',
        '',
        '    [TestMethod]',
        '    public void AnEmptyCartPaysTheStandardFee() =>',
        '        Assert.AreEqual(799, Shipping.ShippingCostCents(0, false));',
        '',
        '    [TestMethod]',
        '    public void ANegativeTotalIsRejected() =>',
        '        Assert.ThrowsExactly<ArgumentOutOfRangeException>(() => Shipping.ShippingCostCents(-1, false));',
        '',
        '    [TestMethod]',
        '    public void AVeryLargeCartDoesNotOverflow()',
        '    {',
        '        Assert.AreEqual(0, Shipping.ShippingCostCents(int.MaxValue, false));',
        '        Assert.AreEqual(1500, Shipping.ShippingCostCents(int.MaxValue, true));',
        '    }',
        '}',
      ),
    },
  ];
}

/**
 * Replaces the exercise of a C# draft with the bug-fixing sample and keeps the rest of the repository, so the SDK
 * pin, the NuGet configuration and the lock files the C# layout requires survive the load.
 *
 * @param draft files of the draft the sample is loaded into
 * @param readme assignment text for the student, already translated
 * @returns the whole new draft
 */
export function replaceCsharpBugFixingExercise(
  draft: readonly WorkspaceFileDto[],
  readme: string,
): readonly WorkspaceFileDto[] {
  return replaceCsharpFiles(draft, buildCsharpBugFixingSample(readme), []);
}
