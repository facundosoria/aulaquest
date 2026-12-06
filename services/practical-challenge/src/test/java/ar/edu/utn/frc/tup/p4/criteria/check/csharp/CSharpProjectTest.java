package ar.edu.utn.frc.tup.p4.criteria.check.csharp;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The C# project model over tree-sitter: the units, names, literals, comments, catches and calls the
 * criteria read. It pins the node types the model depends on, so a grammar change fails here first.
 */
class CSharpProjectTest {

    private static final String SOURCE = """
            using System;

            namespace Demo
            {
                // A comment the model must see.
                public class Greeter
                {
                    private const int DefaultCount = 3;
                    private int calls;

                    public Greeter(int seed)
                    {
                        calls = seed;
                    }

                    public void Greet(string name, int times)
                    {
                        for (int index = 0; index < times; index++)
                        {
                            if (name == null && times > 0)
                            {
                                System.Console.WriteLine("null name");
                            }
                        }
                    }
                }

                public interface IShape
                {
                    double Area();
                }

                public struct Point
                {
                    public int X { get; set; }
                }

                public record Money(decimal Amount, string Currency);

                public enum Color
                {
                    Red
                }

                public sealed class Square : IShape
                {
                    public double Area()
                    {
                        return 1;
                    }
                }
            }
            """;

    @Test
    void readsFilesAndFlagsSyntaxErrors() {
        CSharpProject project = CSharpProject.of(List.of(file("src/Demo.cs", SOURCE), file("README.md", "# hi")));

        assertThat(project.isEmpty()).isFalse();
        assertThat(project.files()).singleElement().satisfies(parsed -> {
            assertThat(parsed.path()).isEqualTo("src/Demo.cs");
            assertThat(parsed.hasErrors()).isFalse();
            assertThat(parsed.lines()).isEqualTo(SOURCE.split("\r\n|\r|\n", -1).length);
        });
        assertThat(CSharpProject.of(List.of(file("README.md", "# hi"))).isEmpty()).isTrue();
    }

    @Test
    void measuresFunctionsWithStatementsNestingAndComplexity() {
        CSharpProject project = CSharpProject.of(List.of(file("src/Demo.cs", SOURCE)));

        assertThat(project.functions()).extracting(CSharpProject.CsFunction::name)
                .containsExactly("Greeter", "Greet", "Area", "Area");
        CSharpProject.CsFunction greet = function(project, "Greet");
        assertThat(greet.parameters()).isEqualTo(2);
        assertThat(greet.statements()).isEqualTo(3);
        assertThat(greet.nesting()).isEqualTo(2);
        assertThat(greet.complexity()).isEqualTo(4);
        assertThat(greet.endLine()).isGreaterThan(greet.line());
        assertThat(greet.length()).isPositive();
    }

    @Test
    void readsTypesWithTheirBaseListAndMutableMembers() {
        CSharpProject project = CSharpProject.of(List.of(file("src/Demo.cs", SOURCE)));

        assertThat(project.types()).extracting(CSharpProject.CsType::name)
                .containsExactly("Greeter", "IShape", "Point", "Money", "Color", "Square");
        CSharpProject.CsType greeter = project.types().get(0);
        assertThat(greeter.methods()).isEqualTo(2);
        assertThat(greeter.mutableFields()).isEqualTo(1);
        assertThat(greeter.inherits()).isFalse();
        assertThat(project.classes()).extracting(CSharpProject.CsType::name)
                .containsExactly("Greeter", "Point", "Money", "Square");

        CSharpProject.CsType square = project.types().get(5);
        assertThat(square.bases()).containsExactly("IShape");
        assertThat(square.inherits()).isTrue();
        assertThat(project.types().get(1).interfaceType()).isTrue();
    }

    @Test
    void readsNamesWithTheirConvention() {
        CSharpProject project = CSharpProject.of(List.of(file("src/Demo.cs", SOURCE)));

        assertThat(project.names()).extracting(CSharpProject.CsName::name).contains("Greeter", "DefaultCount",
                "calls", "seed", "Greet", "name", "times", "index", "IShape", "Point", "X", "Money", "Amount",
                "Currency", "Color", "Square");
        assertThat(project.names()).filteredOn(name -> name.name().equals("DefaultCount"))
                .singleElement().satisfies(name -> {
                    assertThat(name.kind()).isEqualTo(CSharpProject.Kind.FIELD);
                    assertThat(name.constant()).isTrue();
                });
        assertThat(project.names()).filteredOn(name -> name.name().equals("index"))
                .singleElement().satisfies(name -> {
                    assertThat(name.kind()).isEqualTo(CSharpProject.Kind.LOCAL);
                    assertThat(name.imposed()).isTrue();
                });
        assertThat(project.names()).filteredOn(name -> name.name().equals("Greeter") && name.imposed())
                .singleElement().satisfies(name -> assertThat(name.kind()).isEqualTo(CSharpProject.Kind.METHOD));
        assertThat(project.names()).filteredOn(name -> name.name().equals("Amount"))
                .singleElement().satisfies(name -> assertThat(name.kind())
                        .isEqualTo(CSharpProject.Kind.PROPERTY));
    }

    @Test
    void readsLiteralsCommentsAndDebugCalls() {
        CSharpProject project = CSharpProject.of(List.of(file("src/Demo.cs", SOURCE)));

        assertThat(project.literals()).singleElement()
                .satisfies(literal -> assertThat(literal.text()).isEqualTo("\"null name\""));
        assertThat(project.comments()).singleElement()
                .satisfies(comment -> assertThat(comment.text()).contains("A comment the model must see"));
        assertThat(project.debugCalls()).singleElement().satisfies(call -> {
            assertThat(call.text()).isEqualTo("Console.WriteLine");
            assertThat(call.line()).isEqualTo(22);
        });
    }

    @Test
    void reportsOnlyTheDeclarationsThatAreNotUsed() {
        CSharpProject project = CSharpProject.of(List.of(file("src/Demo.cs", SOURCE)));

        assertThat(project.declarations(true, true, true, true, false))
                .extracting(CSharpProject.CsDeclaration::name)
                .containsExactly("DefaultCount", "calls", "seed", "name", "times");
        assertThat(project.declarations(true, true, true, true, true))
                .extracting(CSharpProject.CsDeclaration::name).containsExactly("DefaultCount");
    }

    private CSharpProject.CsFunction function(CSharpProject project, String name) {
        return project.functions().stream().filter(function -> function.name().equals(name)).findFirst()
                .orElseThrow();
    }

    private SourceFile file(String path, String content) {
        return SourceFile.builder().path(path).content(content).build();
    }
}
