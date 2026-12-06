using Microsoft.EntityFrameworkCore;

namespace Exercise.Students;

/// <summary>The single table of the exercise, on top of the in-memory SQLite database.</summary>
public sealed class ExerciseDbContext(DbContextOptions<ExerciseDbContext> options) : DbContext(options)
{
    /// <summary>The students of the project.</summary>
    public DbSet<Student> Students => Set<Student>();

    /// <summary>Maps <see cref="Student"/> to the <c>students</c> table.</summary>
    /// <param name="modelBuilder">The builder EF Core fills with the model of this context.</param>
    protected override void OnModelCreating(ModelBuilder modelBuilder)
    {
        modelBuilder.Entity<Student>(student =>
        {
            student.ToTable("students");
            student.HasKey(item => item.Id);
            student.Property(item => item.Name).IsRequired().HasMaxLength(80);
            student.Property(item => item.Grade).IsRequired();
        });
    }
}
