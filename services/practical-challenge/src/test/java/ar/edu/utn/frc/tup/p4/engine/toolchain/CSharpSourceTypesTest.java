package ar.edu.utn.frc.tup.p4.engine.toolchain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class CSharpSourceTypesTest {

    @Test
    void readsABlockScopedNamespace() {
        assertThat(CSharpSourceTypes.declaredTypes("namespace Exercise.Hidden { public class AdditionTests {} }"))
                .containsExactly("Exercise.Hidden.AdditionTests");
    }

    @Test
    void readsAFileScopedNamespaceAndEveryTypeKind() {
        String source = "namespace Exercise.Hidden;\npublic class A {}\npublic record B(int X);\npublic struct C {}";

        assertThat(CSharpSourceTypes.declaredTypes(source))
                .containsExactly("Exercise.Hidden.A", "Exercise.Hidden.B", "Exercise.Hidden.C");
    }

    @Test
    void aTypeWithoutANamespaceIsNamedByItself() {
        assertThat(CSharpSourceTypes.declaredTypes("public class Loose {}")).containsExactly("Loose");
    }

    @Test
    void ignoresDeclarationsInComments() {
        String source = "// namespace Old;\n/* class Gone {} */\nnamespace Live; public class Kept {}";

        assertThat(CSharpSourceTypes.declaredTypes(source)).containsExactly("Live.Kept");
    }

    @Test
    void aSourceWithoutTypesDeclaresNothing() {
        assertThat(CSharpSourceTypes.declaredTypes("namespace Exercise.Hidden;")).isEmpty();
        assertThat(CSharpSourceTypes.declaredTypes("")).isEmpty();
        assertThat(CSharpSourceTypes.declaredTypes(null)).isEmpty();
    }

    @Test
    void severalNamespacesGiveEveryCombinationAndTheJoinedOne() {
        assertThat(CSharpSourceTypes.declaredTypes("namespace A { class X {} } namespace B { class Y {} }"))
                .contains("A.X", "B.X", "A.Y", "B.Y", "A.B.X", "A.B.Y");
    }

    @Test
    void detectsEveryParameterizedMsTestAttribute() {
        assertThat(CSharpSourceTypes.hasParameterizedCases("[DataTestMethod] public void T() {}")).isTrue();
        assertThat(CSharpSourceTypes.hasParameterizedCases("[ DataRow(1, 2)]")).isTrue();
        assertThat(CSharpSourceTypes.hasParameterizedCases("[DynamicData(nameof(Rows))]")).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "[DataRowAttribute(1)] public void T(int x) {}",
        "[DataTestMethodAttribute] public void T(int x) {}",
        "[DynamicDataAttribute(nameof(Rows))] public void T(int x) {}",
        "[Microsoft.VisualStudio.TestTools.UnitTesting.DataRow(1)] public void T(int x) {}",
        "[global::Microsoft.VisualStudio.TestTools.UnitTesting.DataRow(1)] public void T(int x) {}",
        "[MsTest::DataRow(1)] public void T(int x) {}",
        "[UnitTesting . DataRow(1)] public void T(int x) {}",
        "[TestMethod, DataRow(1)] public void T(int x) {}",
        "[TestMethod,\n  DataRow(1),\n  DataRow(2)]\npublic void T(int x) {}",
        "[DataRow(1), TestMethod] public void T(int x) {}",
        "[method: DataRow(1)] public void T(int x) {}",
        "[DataRow (1)] public void T(int x) {}",
        "[TestMethod, DataTestMethod] public void T(int x) {}",
        "[@DataRow(1)] public void T(int x) {}",
        "[DataSource(\"provider\", \"connection\", \"table\", DataAccessMethod.Sequential)] public void T() {}",
        "using Row = Microsoft.VisualStudio.TestTools.UnitTesting.DataRowAttribute;\n[Row(1)] public void T(int x) {}",
        "public sealed class Rows : DataRowAttribute { }",
        "public sealed class Rows : Attribute, ITestDataSource { }"
    })
    void detectsAParameterizedAttributeHoweverItIsWritten(String source) {
        assertThat(CSharpSourceTypes.hasParameterizedCases(source)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "[TestMethod] public void T() { DataRow row = table.Rows[0]; }",
        "void Use(int position, DataRow row) {}",
        "var rows = new List<DataRow>();",
        "[TestCategory(\"DataRow\")] public void T() {}",
        "[TestMethod] public void DataRowIsRead() {}",
        "var size = wide ? full : DataRowCount;",
        "[TestMethod, Timeout(1000)] public void T() {}",
        "[DataRowSet] class C {}"
    })
    void codeThatOnlyNamesARowIsNotParameterized(String source) {
        assertThat(CSharpSourceTypes.hasParameterizedCases(source)).isFalse();
    }

    @Test
    void aPlainTestMethodAndACommentAreNotParameterized() {
        assertThat(CSharpSourceTypes.hasParameterizedCases("[TestMethod] public void T() {}")).isFalse();
        assertThat(CSharpSourceTypes.hasParameterizedCases("// [DataRow(1)]\n/* [DynamicData(x)] */")).isFalse();
        assertThat(CSharpSourceTypes.hasParameterizedCases("[DataRowExtra] class C {}")).isFalse();
        assertThat(CSharpSourceTypes.hasParameterizedCases(null)).isFalse();
    }
}
