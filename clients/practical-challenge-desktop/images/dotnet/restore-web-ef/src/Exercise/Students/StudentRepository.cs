using Microsoft.EntityFrameworkCore;

namespace Exercise.Students;

/// <summary>Reads and writes the students of the in-memory SQLite database.</summary>
public sealed class StudentRepository(ExerciseDbContext db)
{
    /// <summary>Students whose name starts with the prefix, ignoring case, ordered by name.</summary>
    /// <param name="prefix">How the name starts; an empty prefix matches every student.</param>
    /// <param name="cancellationToken">Cancels the query.</param>
    /// <returns>The matching students, ordered by name.</returns>
    public Task<List<Student>> FindByNameStartingWithAsync(string prefix, CancellationToken cancellationToken = default)
    {
        // The filter runs in SQLite: ToLower() becomes lower(...) and StartsWith() becomes a LIKE, so the whole
        // roster never travels to the application just to be filtered here.
        var wanted = prefix.ToLowerInvariant();

        return db.Students
            .Where(student => student.Name.ToLower().StartsWith(wanted))
            .OrderBy(student => student.Name)
            .ToListAsync(cancellationToken);
    }

    /// <summary>Every student, ordered by name.</summary>
    /// <param name="cancellationToken">Cancels the query.</param>
    /// <returns>The whole roster, ordered by name.</returns>
    public Task<List<Student>> FindAllOrderedByNameAsync(CancellationToken cancellationToken = default) =>
        db.Students.OrderBy(student => student.Name).ToListAsync(cancellationToken);

    /// <summary>Stores a new student, letting the database assign the id.</summary>
    /// <param name="name">Name of the new student.</param>
    /// <param name="grade">Grade of the new student.</param>
    /// <param name="cancellationToken">Cancels the insert.</param>
    /// <returns>The stored student.</returns>
    public async Task<Student> AddAsync(string name, int grade, CancellationToken cancellationToken = default)
    {
        var created = new Student { Name = name, Grade = grade };
        db.Students.Add(created);
        await db.SaveChangesAsync(cancellationToken);
        return created;
    }
}
