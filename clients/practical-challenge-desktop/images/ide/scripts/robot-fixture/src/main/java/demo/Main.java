package demo;

public class Main {
    public static void main(String[] args) {
        StudentService service = new StudentService();
        service.add(new Student("421442", "Ana", 8.5));
        service.add(new Student("421443", "Luis", 6.0));

        String wanted = new String("421442");
        Student found = service.findByLegajo(wanted);
        System.out.println(found == null ? "No encontrado" : found.getName());
        System.out.println("Promedio: " + service.average());
    }
}
