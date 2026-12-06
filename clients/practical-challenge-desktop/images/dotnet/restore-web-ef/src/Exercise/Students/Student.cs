namespace Exercise.Students;

/// <summary>A student of the roster.</summary>
public sealed class Student
{
    public int Id { get; set; }

    public string Name { get; set; } = string.Empty;

    public int Grade { get; set; }
}
