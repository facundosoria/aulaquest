package ar.edu.utn.frc.tup.p4.criteria.check.java;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;

import java.util.List;

/**
 * Two small Java projects: one that follows every convention the Java criteria check, and one that
 * breaks them in known places. The tests pin the exact result on each.
 */
final class JavaSamples {

    private JavaSamples() {
    }

    /** A project with no violations of any of the six Java criteria. */
    static List<SourceFile> clean() {
        return List.of(
                file("src/main/java/demo/Inventory.java", """
                        package demo;

                        import java.util.ArrayList;
                        import java.util.List;

                        /** Keeps the names of the products in stock. */
                        public class Inventory {

                            private final List<String> products = new ArrayList<>();

                            public void add(String product) {
                                if (product == null || product.isBlank()) {
                                    throw new IllegalArgumentException("The product needs a name");
                                }
                                products.add(product);
                            }

                            public int count() {
                                return products.size();
                            }

                            public boolean contains(String product) {
                                return products.contains(product);
                            }

                            public String describe() {
                                StringBuilder text = new StringBuilder();
                                for (String product : products) {
                                    text.append(product).append(';');
                                }
                                return text.toString();
                            }
                        }
                        """),
                file("src/main/java/demo/Main.java", """
                        package demo;

                        /** Entry point. */
                        public class Main {

                            public static void main(String[] args) {
                                Inventory inventory = new Inventory();
                                inventory.add("pencil");
                                System.out.println(inventory.count());
                            }
                        }
                        """));
    }

    /** A project that breaks the Java criteria in the places the tests know. */
    static List<SourceFile> violations() {
        return List.of(
                file("src/main/java/demo/Calculator.java", """
                        package demo;

                        import java.util.List;
                        import java.util.ArrayList;

                        public class Calculator {

                            private int unusedField;
                            private int total;

                            public int compute(int a, int b, int c, int d, int e, int f) {
                                int leftover = 5;
                                int r = 0;
                                if (a > 0) {
                                    if (b > 0) {
                                        if (c > 0) {
                                            if (d > 0) {
                                                r = a + b + c + d;
                                            }
                                        }
                                    }
                                }
                                total = r;
                                return r;
                            }

                            private void neverCalled() {
                                total = 0;
                            }

                            public void risky() {
                                try {
                                    compute(1, 2, 3, 4, 5, 6);
                                } catch (Exception error) {
                                }
                                System.out.println("debug " + total);
                                new ArrayList<String>();
                            }

                            public void BadName() {
                                total = 1;
                            }
                        }
                        """),
                file("src/main/java/demo/Main.java", """
                        package demo;

                        public class Main {

                            public static void main(String[] args) {
                                try {
                                    new Calculator().risky();
                                } catch (RuntimeException failure) {
                                    throw new IllegalStateException("failed");
                                }
                                System.out.println("done");
                            }
                        }
                        """));
    }

    /** A project that repeats the same long block twice, in two files. */
    static List<SourceFile> duplicated() {
        String body = """
                public class %s {

                    public int total(int[] values) {
                        int sum = 0;
                        for (int index = 0; index < values.length; index++) {
                            if (values[index] > 10) {
                                sum += values[index] * 2;
                            } else {
                                sum -= values[index];
                            }
                        }
                        return sum;
                    }
                }
                """;
        return List.of(file("src/main/java/demo/First.java", body.formatted("First")),
                file("src/main/java/demo/Second.java", body.formatted("Second")),
                file("src/main/java/demo/Other.java", """
                        public class Other {

                            public String greet(String name) {
                                return "Hello " + name;
                            }
                        }
                        """));
    }

    /** A project with an interface, an abstract class, two subclasses and an enum that implements. */
    static List<SourceFile> oop() {
        return List.of(
                file("src/main/java/shapes/Shape.java", """
                        package shapes;

                        public interface Shape {
                            double area();
                        }
                        """),
                file("src/main/java/shapes/Base.java", """
                        package shapes;

                        public abstract class Base implements Shape {
                            public abstract String name();
                        }
                        """),
                file("src/main/java/shapes/Circle.java", """
                        package shapes;

                        public class Circle extends Base {
                            public double area() {
                                return 3.14;
                            }

                            public String name() {
                                return "circle";
                            }
                        }
                        """),
                file("src/main/java/shapes/Square.java", """
                        package shapes;

                        public class Square extends Base {
                            public double area() {
                                return 4.0;
                            }

                            public String name() {
                                return "square";
                            }
                        }
                        """),
                file("src/main/java/shapes/Mode.java", """
                        package shapes;

                        public enum Mode implements Runnable {
                            FAST;

                            public void run() {
                            }
                        }
                        """));
    }

    /** A project with two JUnit 5 tests and one parameterized test, in one file. */
    static List<SourceFile> withTests() {
        return List.of(file("src/test/java/demo/InventoryTest.java", """
                package demo;

                import org.junit.jupiter.api.Test;
                import org.junit.jupiter.params.ParameterizedTest;

                class InventoryTest {

                    @Test
                    void addsAProduct() {
                    }

                    @Test
                    void rejectsABlankName() {
                    }

                    @ParameterizedTest
                    void countsManyProducts(int count) {
                    }

                    void helper() {
                    }
                }
                """));
    }

    private static SourceFile file(String path, String content) {
        return SourceFile.builder().path(path).content(content).build();
    }
}
