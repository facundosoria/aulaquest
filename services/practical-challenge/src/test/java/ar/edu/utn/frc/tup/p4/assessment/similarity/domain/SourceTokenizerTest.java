package ar.edu.utn.frc.tup.p4.assessment.similarity.domain;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** What the normalization keeps and what it throws away. */
class SourceTokenizerTest {

    private static List<Long> hashes(String path, String content) {
        return SourceTokenizer.tokenize(path, content).stream().map(Token::hash).toList();
    }

    @Test
    void renamingIdentifiersAndChangingLiteralsDoesNotChangeTheTokens() {
        String original = "int total = add(first, 10);\nString name = \"ana\";";
        String renamed = "int sum = plus(a, 99);\nString label = 'bob';";

        assertThat(hashes("A.java", renamed)).isEqualTo(hashes("A.java", original));
    }

    @Test
    void keywordsAndPunctuationStayAsTheyAre() {
        assertThat(hashes("A.java", "if (x) { return 1; }")).isNotEqualTo(hashes("A.java", "while (x) { return 1; }"));
        assertThat(hashes("A.java", "a + b")).isNotEqualTo(hashes("A.java", "a - b"));
    }

    @Test
    void commentsAndFormattingAreIgnored() {
        String commented = "// a note\nint x = 1; /* another\nnote */ int y = 2;";
        String compact = "int x=1;int y=2;";

        assertThat(hashes("A.java", commented)).isEqualTo(hashes("A.java", compact));
    }

    @Test
    void theCommentStyleFollowsTheExtension() {
        assertThat(hashes("a.py", "# comment\nx = 1")).isEqualTo(hashes("a.py", "x = 1"));
        assertThat(hashes("a.sql", "-- comment\nSELECT 1")).isEqualTo(hashes("a.sql", "SELECT 1"));
        assertThat(hashes("a.py", "x = 1 // 2")).hasSize(hashes("a.py", "x = 1 / / 2").size());
    }

    @Test
    void tracksTheLineOfEachTokenAcrossCommentsAndMultilineStrings() {
        List<Token> tokens = SourceTokenizer.tokenize("A.java", "a;\n/* x\n y */\nb = `one\ntwo`;\nc;");

        assertThat(tokens).extracting(Token::line).containsExactly(1, 1, 4, 4, 4, 5, 6, 6);
    }

    @Test
    void anUnterminatedStringOrCommentEndsAtTheEndOfTheText() {
        assertThat(hashes("A.java", "x = \"open")).hasSize(3);
        assertThat(hashes("A.java", "x /* never closed")).hasSize(1);
        assertThat(hashes("A.java", "s = 'a\\'b';")).hasSize(4);
    }

    @Test
    void numbersWithDecimalsAreOneToken() {
        assertThat(hashes("A.java", "x = 3.14;")).hasSize(4);
    }

    @Test
    void importsAndPackagesAreDroppedWhereverTheyAreWritten() {
        String body = "class A { int x = 1; }";

        assertThat(hashes("A.java", "package a.b;\nimport java.util.List;\nimport static a.B.c;\n" + body))
                .isEqualTo(hashes("A.java", body));
        assertThat(hashes("a.ts", "import {\n  A,\n  B\n} from './x';\nimport y from 'y'\n" + body))
                .isEqualTo(hashes("a.ts", body));
        assertThat(hashes("a.py", "import os\nfrom x import (a,\n  b)\nx = 1"))
                .isEqualTo(hashes("a.py", "x = 1"));
    }

    @Test
    void aDynamicImportOrAWordInTheMiddleOfALineIsCode() {
        assertThat(hashes("a.js", "import('x');")).hasSize(5);
        assertThat(hashes("A.java", "x = import1;")).hasSize(4);
    }

    @Test
    void usingDirectivesAndPreprocessorLinesAreDroppedButAUsingStatementIsNot() {
        String body = "class A { int x = 1; }";

        assertThat(hashes("A.cs", "using System;\nusing static System.Math;\n#nullable disable\n" + body))
                .isEqualTo(hashes("A.cs", body));
        assertThat(hashes("A.cs", "using (var r = open()) { }")).isNotEmpty();
        assertThat(hashes("a.c", "#include <stdio.h>\nint x;")).isEqualTo(hashes("a.c", "int x;"));
    }

    @Test
    void markupAndStyleSheetsKeepTheirNamesAndValues() {
        assertThat(hashes("a.css", ".card { color: red; }")).isNotEqualTo(hashes("a.css", ".box { color: blue; }"));
        assertThat(hashes("a.css", ".card { color: red; }")).isEqualTo(hashes("a.css", ".card{color:red;}"));
        assertThat(hashes("a.html", "<p class=\"x\">10</p>")).isNotEqualTo(hashes("a.html", "<p class=\"y\">11</p>"));
        assertThat(SourceTokenizer.isLiteral("a/b.SCSS")).isTrue();
        assertThat(SourceTokenizer.isLiteral("a/b.java")).isFalse();
        assertThat(SourceTokenizer.isLiteral(null)).isFalse();
    }

    @Test
    void htmlCommentsAreIgnored() {
        assertThat(hashes("a.html", "<!-- note\nmore -->\n<p>x</p>")).isEqualTo(hashes("a.html", "<p>x</p>"));
        assertThat(SourceTokenizer.tokenize("a.html", "<!-- a\nb -->\n<p>")).extracting(Token::line)
                .containsExactly(3, 3, 3);
        assertThat(hashes("a.html", "<!-- never closed")).isEmpty();
    }
}
