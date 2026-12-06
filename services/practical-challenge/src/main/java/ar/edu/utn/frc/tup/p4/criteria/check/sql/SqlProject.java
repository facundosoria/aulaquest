package ar.edu.utn.frc.tup.p4.criteria.check.sql;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;

import net.sf.jsqlparser.JSQLParserException;
import net.sf.jsqlparser.expression.Alias;
import net.sf.jsqlparser.expression.operators.relational.ExistsExpression;
import net.sf.jsqlparser.parser.ASTNodeAccess;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.parser.Node;
import net.sf.jsqlparser.schema.Column;
import net.sf.jsqlparser.schema.Table;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.select.FromItem;
import net.sf.jsqlparser.statement.select.Join;
import net.sf.jsqlparser.statement.select.PlainSelect;
import net.sf.jsqlparser.statement.select.SelectVisitor;
import net.sf.jsqlparser.statement.select.SetOperationList;
import net.sf.jsqlparser.util.TablesNamesFinder;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The SQL answers of a submission read with JSqlParser. Only the structure is read: nothing is executed. A file
 * that cannot be read is marked with its reason, and the criteria report it as pending instead of guessing.
 */
@SuppressWarnings({
    "PMD.CommentSize",
    "PMD.GodClass",
    "PMD.AvoidFieldNameMatchingMethodName",
    "PMD.AvoidInstantiatingObjectsInLoops",
    "PMD.LinguisticNaming",
    "PMD.UseDiamondOperator"})
public final class SqlProject {

    /** Tool name in the evidence. */
    public static final String TOOL = "jsqlparser";

    /** Tool version, as declared in the pom. */
    public static final String VERSION = "5.4";

    /** Maximum files read. */
    public static final int MAX_FILES = 50;

    /** Maximum size of a file, in characters. */
    public static final int MAX_FILE_CHARACTERS = 200_000;

    /** Maximum characters of the reason of a read error. */
    private static final int MAX_REASON = 160;

    /** The read files, sorted by path. */
    private final List<SqlFile> files;

    /**
     * An SQL file.
     *
     * @param path file path
     * @param statements the read statements; empty when the file could not be read
     * @param error why it could not be read, or null when it was read
     */
    public record SqlFile(String path, List<Statement> statements, String error) {
    }

    /**
     * A SELECT query of the file, including subqueries.
     *
     * @param file file path
     * @param select the query
     * @param line first line of the query, or 1 when the parser does not report it
     * @param insideExists whether it is inside an EXISTS
     * @param ancestors the queries that contain it, from the closest to the farthest
     */
    public record Query(String file, PlainSelect select, int line, boolean insideExists,
            List<PlainSelect> ancestors) {

        /**
         * Whether it is a subquery.
         * @return true when another query contains it
         */
        public boolean nested() {
            return !ancestors.isEmpty();
        }
    }

    private SqlProject(List<SqlFile> parsed) {
        this.files = parsed;
    }

    /**
     * Reads the SQL files of a submission.
     * @param all every file of the submission
     * @return the project
     * @throws IllegalArgumentException if the submission exceeds the limits
     */
    public static SqlProject of(List<SourceFile> all) {
        List<SourceFile> sql = all.stream().filter(SqlProject::isSql)
                .sorted(Comparator.comparing(SourceFile::getPath)).toList();
        if (sql.size() > MAX_FILES) {
            throw new IllegalArgumentException("La entrega tiene más de " + MAX_FILES + " archivos SQL");
        }
        List<SqlFile> parsed = new ArrayList<>();
        for (SourceFile file : sql) {
            parsed.add(read(file));
        }
        return new SqlProject(List.copyOf(parsed));
    }

    private static boolean isSql(SourceFile file) {
        return file.getPath() != null && file.getContent() != null
                && file.getPath().toLowerCase(Locale.ROOT).endsWith(".sql");
    }

    private static SqlFile read(SourceFile file) {
        if (file.getContent().length() > MAX_FILE_CHARACTERS) {
            return new SqlFile(file.getPath(), List.of(), "el archivo supera " + MAX_FILE_CHARACTERS + " caracteres");
        }
        try {
            return new SqlFile(file.getPath(), List.copyOf(CCJSqlParserUtil.parseStatements(file.getContent(),
                    parser -> parser.withSquareBracketQuotation(true)).getStatements()), null);
        } catch (JSQLParserException | RuntimeException failure) {
            return new SqlFile(file.getPath(), List.of(), reasonOf(failure));
        }
    }

    private static String reasonOf(Exception failure) {
        String message = failure.getMessage() == null ? "formato incorrecto" : failure.getMessage();
        // The parser message carries the error line in its first line; the rest is the token list.
        int end = message.indexOf('\n');
        String first = (end < 0 ? message : message.substring(0, end)).strip();
        return first.length() > MAX_REASON ? first.substring(0, MAX_REASON) : first;
    }

    /**
     * Whether the submission has no SQL files.
     * @return true when there is none
     */
    public boolean isEmpty() {
        return files.isEmpty();
    }

    /**
     * The files.
     * @return the read files, sorted by path
     */
    public List<SqlFile> files() {
        return files;
    }

    /**
     * The files that could not be read.
     * @return one per file, with its reason
     */
    public List<SqlFile> unreadable() {
        return files.stream().filter(file -> file.error() != null).toList();
    }

    /**
     * Every SELECT query, with the subqueries, in file and appearance order.
     * @return the queries
     */
    public List<Query> queries() {
        List<Query> found = new ArrayList<>();
        for (SqlFile file : files) {
            for (Statement statement : file.statements()) {
                Collector collector = new Collector(file.path(), found);
                statement.accept(collector, null);
            }
        }
        return List.copyOf(found);
    }

    /**
     * Whether the submission uses a set operation (UNION, INTERSECT, EXCEPT).
     * @return one entry per operation, with the file and line
     */
    public List<Occurrence> setOperations() {
        List<Occurrence> found = new ArrayList<>();
        for (SqlFile file : files) {
            for (Statement statement : file.statements()) {
                statement.accept(new TablesNamesFinder<Void>() {
                    {
                        init(false);
                    }

                    @Override
                    public <S> Void visit(SetOperationList list, S context) {
                        found.add(new Occurrence(file.path(), lineOf(list), "UNION"));
                        return super.visit(list, context);
                    }
                }, null);
            }
        }
        return List.copyOf(found);
    }

    /**
     * A place in a file.
     *
     * @param file file path
     * @param line line
     * @param what what is there
     */
    public record Occurrence(String file, int line, String what) {
    }

    /**
     * Names a query can be referred by from its columns: alias or table name.
     * @param select the query
     * @return the names in lowercase
     */
    public static Set<String> declaredNames(PlainSelect select) {
        Set<String> names = new HashSet<>();
        addName(names, select.getFromItem());
        if (select.getJoins() != null) {
            for (Join join : select.getJoins()) {
                addName(names, join.getRightItem());
            }
        }
        return names;
    }

    private static void addName(Set<String> names, FromItem item) {
        if (item == null) {
            return;
        }
        if (item.getAlias() != null) {
            names.add(item.getAlias().getName().toLowerCase(Locale.ROOT));
        } else if (item instanceof Table table) {
            names.add(table.getName().toLowerCase(Locale.ROOT));
        }
    }

    /**
     * The names columns are qualified with inside a query, including its subqueries.
     * @param select the query
     * @return the qualifiers in lowercase
     */
    public static Set<String> qualifiersUsed(PlainSelect select) {
        Set<String> qualifiers = new HashSet<>();
        SelectVisitor<Void> finder = new TablesNamesFinder<>() {
            {
                init(false);
            }

            @Override
            public <S> Void visit(Column column, S context) {
                if (column.getTable() != null && column.getTable().getName() != null) {
                    qualifiers.add(column.getTable().getName().toLowerCase(Locale.ROOT));
                }
                return super.visit(column, context);
            }
        };
        select.accept(finder, null);
        return qualifiers;
    }

    /**
     * The aliases the query declares for its tables and columns.
     * @param select the query, without its subqueries
     * @return one entry per alias, with its approximate line
     */
    public static List<AliasUse> aliasesOf(PlainSelect select) {
        List<AliasUse> found = new ArrayList<>();
        collectAlias(found, select.getFromItem(), "table");
        if (select.getJoins() != null) {
            select.getJoins().forEach(join -> collectAlias(found, join.getRightItem(), "table"));
        }
        if (select.getSelectItems() != null) {
            select.getSelectItems().forEach(item -> {
                if (item.getAlias() != null) {
                    found.add(new AliasUse(item.getAlias().getName(), "column", lineOf(item)));
                }
            });
        }
        return found;
    }

    private static void collectAlias(List<AliasUse> found, FromItem item, String kind) {
        Alias alias = item == null ? null : item.getAlias();
        if (alias != null) {
            found.add(new AliasUse(alias.getName(), kind, lineOf(item)));
        }
    }

    /**
     * A declared alias.
     *
     * @param name the alias, unquoted
     * @param kind {@code table} or {@code column}
     * @param line line where it is declared
     */
    public record AliasUse(String name, String kind, int line) {
    }

    /**
     * First line of a tree node.
     * @param node the node
     * @return the line, or 1 when the parser does not report it
     */
    public static int lineOf(Object node) {
        if (node instanceof ASTNodeAccess access) {
            Node ast = access.getASTNode();
            if (ast != null && ast.jjtGetFirstToken() != null && ast.jjtGetFirstToken().beginLine > 0) {
                return ast.jjtGetFirstToken().beginLine;
            }
        }
        return 1;
    }

    /**
     * Walks a statement recording each SELECT with the context it appears in.
     */
    private static final class Collector extends TablesNamesFinder<Void> {

        /** File being walked. */
        private final String path;

        /** Where what is found is recorded. */
        private final List<Query> found;

        /** Open queries, the closest first. */
        private final Deque<PlainSelect> open = new ArrayDeque<>();

        /** How many EXISTS surround what is visited. */
        private int exists;

        Collector(String filePath, List<Query> target) {
            this.path = filePath;
            this.found = target;
            // The table walk needs its initial state before visiting the first table.
            init(false);
        }

        @Override
        public <S> Void visit(PlainSelect plainSelect, S context) {
            found.add(new Query(path, plainSelect, lineOf(plainSelect), exists > 0, List.copyOf(open)));
            open.push(plainSelect);
            try {
                return super.visit(plainSelect, context);
            } finally {
                open.pop();
            }
        }

        @Override
        public <S> Void visit(ExistsExpression existsExpression, S context) {
            exists++;
            try {
                return super.visit(existsExpression, context);
            } finally {
                exists--;
            }
        }
    }
}
