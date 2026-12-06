namespace Exercise.Students;

/// <summary>Implements the exercise: the names of the students whose name starts with a prefix.</summary>
public sealed class StudentService(StudentRepository students)
{
    /// <summary>
    /// Names of the students whose name starts with <paramref name="prefix"/>, ignoring case, ordered by name.
    /// An empty prefix returns every name.
    /// </summary>
    /// <remarks>
    /// STARTER WITH A BUG ON PURPOSE: the prefix is ignored and every student is returned, so the visible
    /// tests fail until you implement the real filtering. <see cref="StudentRepository"/> already has the
    /// query you need: <see cref="StudentRepository.FindByNameStartingWithAsync"/>.
    /// </remarks>
    /// <param name="prefix">How the name starts; an empty or absent prefix means every student.</param>
    /// <param name="cancellationToken">Cancels the query.</param>
    /// <returns>The matching names, ordered by name.</returns>
    public async Task<IReadOnlyList<string>> NamesStartingWithAsync(
        string? prefix,
        CancellationToken cancellationToken = default)
    {
        var roster = await students.FindAllOrderedByNameAsync(cancellationToken);

        return roster.Select(student => student.Name).ToArray();
    }

    /// <summary>Stores a student in the in-memory database.</summary>
    /// <param name="input">Name and grade of the new student.</param>
    /// <param name="cancellationToken">Cancels the insert.</param>
    /// <returns>The stored student.</returns>
    public Task<Student> AddAsync(NewStudent input, CancellationToken cancellationToken = default) =>
        students.AddAsync(input.Name, input.Grade, cancellationToken);
}
