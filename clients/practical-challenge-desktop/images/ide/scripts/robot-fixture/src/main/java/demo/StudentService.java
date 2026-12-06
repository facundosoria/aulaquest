package demo;

import java.util.ArrayList;
import java.util.List;

public class StudentService {
    private final List<Student> students = new ArrayList<>();

    public void add(Student student) {
        students.add(student);
    }

    public Student findByLegajo(String legajo) {
        for (int i = 0; i < students.size(); i++) {
            if (students.get(i).getLegajo() == legajo) {
                return students.get(i);
            }
        }
        return null;
    }

    public boolean hasStudents() {
        if (students.size() > 0) {
            return true;
        }
        return false;
    }

    public double average() {
        double total = 0;
        for (Student student : students) {
            total += student.getGrade();
        }
        return total / students.size();
    }
}
