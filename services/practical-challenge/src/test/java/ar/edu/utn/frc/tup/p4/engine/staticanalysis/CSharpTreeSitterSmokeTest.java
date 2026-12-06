package ar.edu.utn.frc.tup.p4.engine.staticanalysis;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.util.LinkedHashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.treesitter.TSNode;
import org.treesitter.TSParser;
import org.treesitter.TSTree;
import org.treesitter.TreeSitterCSharp;
import org.treesitter.utils.NativeUtils;

/**
 * Feasibility spike (Plan 10, D1): proves the {@code tree-sitter-c-sharp} artifact loads its native library
 * next to the project {@code tree-sitter} runtime and parses C# into the node types the analyzers will need.
 *
 * <p>The dump printed by this test is the source of the node-type reference table used by Phase A and Phase B.
 * Nothing here is an analyzer: it only reads structure.
 */
class CSharpTreeSitterSmokeTest {

    /** C# sample covering every construct the C# criteria and static checks have to read. */
    private static final String SOURCE = """
            // Sample used by the D1 spike: it exercises the syntax the analyzers must see.
            using System;

            namespace Demo.App
            {
                public class Greeter
                {
                    private const int DefaultCount = 3;

                    public Greeter() { }

                    public void Greet(string name, int times)
                    {
                        for (int i = 0; i < times; i++)
                        {
                            if (name == null)
                            {
                                Console.WriteLine("null name");
                            }
                            else
                            {
                                Console.WriteLine("Hello " + name);
                            }
                        }
                    }

                    public int Sum(int limit)
                    {
                        int total = 0;
                        int index = 0;
                        while (index < limit)
                        {
                            total += index;
                            index++;
                        }
                        return total;
                    }

                    public string Describe(int code)
                    {
                        switch (code)
                        {
                            case 1:
                                return "one";
                            default:
                                return "other";
                        }
                    }

                    public void SafeRun()
                    {
                        try
                        {
                            Console.WriteLine("run");
                        }
                        catch (Exception ex)
                        {
                            Console.WriteLine(ex.Message);
                        }
                    }
                }
            }
            """;

    @Test
    void parsesCSharpWithTheProjectRuntime() {
        TSParser parser = new TSParser();
        assertTrue(parser.setLanguage(new TreeSitterCSharp()), "the C# grammar must be ABI compatible");

        TSTree tree = parser.parseString(null, SOURCE);
        assertNotNull(tree);
        TSNode root = tree.getRootNode();
        assertFalse(root.hasError(), "the sample must parse without syntax errors");

        Set<String> types = new LinkedHashSet<>();
        StringBuilder dump = new StringBuilder();
        collect(root, 0, types, dump);
        System.out.println("CSHARP_NATIVE_LIB=" + NativeUtils.libFile("lib/tree-sitter-c-sharp"));
        System.out.println("CSHARP_NODE_DUMP_BEGIN\n" + dump + "CSHARP_NODE_DUMP_END");
        System.out.println("CSHARP_NODE_TYPES=" + types);

        for (String expected : new String[] {
            "namespace_declaration", "class_declaration", "constructor_declaration", "method_declaration",
            "parameter", "try_statement", "catch_clause", "catch_declaration", "invocation_expression",
            "member_access_expression", "identifier", "string_literal", "integer_literal",
            "if_statement", "for_statement", "while_statement", "switch_statement", "switch_section",
            "comment"}) {
            assertTrue(types.contains(expected), "missing node type " + expected + " in " + types);
        }
    }

    /**
     * The production image is distroless linux, so the grammar has to ship the linux shared objects the same way
     * the JavaScript grammar already does.
     */
    @Test
    void shipsTheSameLinuxNativeLibrariesAsTheJavaScriptGrammar() {
        for (String resource : new String[] {
            "lib/x86_64-linux-gnu-tree-sitter-c-sharp.so",
            "lib/aarch64-linux-gnu-tree-sitter-c-sharp.so",
            "lib/x86_64-linux-gnu-tree-sitter-javascript.so",
            "lib/aarch64-linux-gnu-tree-sitter-javascript.so"}) {
            assertNotNull(resourceOf(resource), "missing classpath resource " + resource);
        }
    }

    private static InputStream resourceOf(String name) {
        return CSharpTreeSitterSmokeTest.class.getClassLoader().getResourceAsStream(name);
    }

    private static void collect(TSNode node, int depth, Set<String> types, StringBuilder dump) {
        types.add(node.getType());
        dump.append("  ".repeat(depth)).append(node.getType())
                .append(node.isNamed() ? "" : " (anonymous)").append('\n');
        for (int i = 0; i < node.getChildCount(); i++) {
            collect(node.getChild(i), depth + 1, types, dump);
        }
    }
}
