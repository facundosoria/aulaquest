package demo;

public class Student {
    private final String legajo;
    private final String name;
    private final double grade;

    public Student(String legajo, String name, double grade) {
        this.legajo = legajo;
        this.name = name;
        this.grade = grade;
    }

    public String getLegajo() {
        return legajo;
    }

    public String getName() {
        return name;
    }

    public double getGrade() {
        return grade;
    }
}
