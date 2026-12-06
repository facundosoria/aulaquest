namespace Exercise.Students;

/// <summary>Implements the exercise: the names of the students whose name starts with a prefix.</summary>
public sealed class StudentService(StudentRoster roster)
{
    /// <summary>
    /// Names of the students whose name starts with <paramref name="prefix"/>, ignoring case, ordered by name.
    /// An empty prefix returns every name.
    /// </summary>
    /// <remarks>
    /// STARTER WITH A BUG ON PURPOSE: the prefix is ignored and every student is returned, so the visible
    /// tests fail until you implement the real filtering.
    /// </remarks>
    /// <param name="prefix">How the name starts; an empty or absent prefix means every student.</param>
    /// <returns>The matching names, ordered by name.</returns>
    public Task<IReadOnlyList<string>> NamesStartingWithAsync(string? prefix)
    {
        var names = roster.All()
            .Select(student => student.Name)
            .OrderBy(name => name, StringComparer.Ordinal)
            .ToArray();

        return Task.FromResult<IReadOnlyList<string>>(names);
    }

    /// <summary>Adds a student to the in-memory roster.</summary>
    /// <param name="input">Name and grade of the new student.</param>
    /// <returns>The stored student.</returns>
    public Task<Student> AddAsync(NewStudent input) =>
        Task.FromResult(roster.Add(input.Name, input.Grade));
}
