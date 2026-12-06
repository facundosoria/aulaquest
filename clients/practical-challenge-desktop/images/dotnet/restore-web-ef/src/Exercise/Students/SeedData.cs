namespace Exercise.Students;

/// <summary>Creates the schema of a fresh database and seeds the roster.</summary>
public static class SeedData
{
    /// <summary>
    /// Creates the schema when it does not exist yet and inserts the five students.
    /// </summary>
    /// <remarks>
    /// The ids are fixed on purpose, so every start of the service begins from exactly this catalog. Inserting them
    /// twice would break the primary key, which is what would happen if the database outlived the process.
    /// </remarks>
    /// <param name="db">The context of the in-memory database.</param>
    public static void Apply(ExerciseDbContext db)
    {
        db.Database.EnsureCreated();
        db.Students.AddRange(
            new Student { Id = 1, Name = "Ada Lovelace", Grade = 9 },
            new Student { Id = 2, Name = "Alan Turing", Grade = 8 },
            new Student { Id = 3, Name = "Grace Hopper", Grade = 10 },
            new Student { Id = 4, Name = "Linus Torvalds", Grade = 7 },
            new Student { Id = 5, Name = "Margaret Hamilton", Grade = 9 });
        db.SaveChanges();
    }
}
