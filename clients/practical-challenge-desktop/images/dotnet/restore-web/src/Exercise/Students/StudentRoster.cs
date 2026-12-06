namespace Exercise.Students;

/// <summary>
/// The students of this project, held in memory for the life of the process.
/// </summary>
/// <remarks>
/// This variant has no database and no files: the roster below is created when the process starts and it is
/// thrown away when the process stops, so every start begins from exactly these five students.
/// </remarks>
public sealed class StudentRoster
{
    private readonly Lock gate = new();

    private readonly List<Student> students =
    [
        new Student { Id = 1, Name = "Ada Lovelace", Grade = 9 },
        new Student { Id = 2, Name = "Alan Turing", Grade = 8 },
        new Student { Id = 3, Name = "Grace Hopper", Grade = 10 },
        new Student { Id = 4, Name = "Linus Torvalds", Grade = 7 },
        new Student { Id = 5, Name = "Margaret Hamilton", Grade = 9 },
    ];

    /// <summary>Every student currently on the roster, in insertion order.</summary>
    /// <returns>A copy of the roster, safe to enumerate while another request adds a student.</returns>
    public IReadOnlyList<Student> All()
    {
        lock (gate)
        {
            return [.. students];
        }
    }

    /// <summary>Adds a student, assigning the next free id.</summary>
    /// <param name="name">Name of the new student.</param>
    /// <param name="grade">Grade of the new student.</param>
    /// <returns>The stored student.</returns>
    public Student Add(string name, int grade)
    {
        lock (gate)
        {
            var created = new Student
            {
                Id = students.Count == 0 ? 1 : students.Max(student => student.Id) + 1,
                Name = name,
                Grade = grade,
            };
            students.Add(created);
            return created;
        }
    }
}
