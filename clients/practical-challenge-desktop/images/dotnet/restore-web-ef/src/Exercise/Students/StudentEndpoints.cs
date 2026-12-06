namespace Exercise.Students;

/// <summary>The HTTP surface of the exercise.</summary>
public static class StudentEndpoints
{
    /// <summary>Maps the students routes.</summary>
    /// <param name="app">The application the routes are added to.</param>
    /// <returns>The same application, so the calls can be chained.</returns>
    public static IEndpointRouteBuilder MapStudentEndpoints(this IEndpointRouteBuilder app)
    {
        // GET /students?prefix= - the endpoint the exercise is graded through. An absent prefix is an empty one.
        app.MapGet("/students", async (string? prefix, StudentService students) =>
            Results.Ok(await students.NamesStartingWithAsync(prefix)));

        // POST /students - not part of the exercise: it is already implemented so you can see the roster change,
        // and so you can watch the data disappear when the process restarts.
        app.MapPost("/students", async (NewStudent input, StudentService students) =>
        {
            if (string.IsNullOrWhiteSpace(input.Name))
            {
                return Results.BadRequest(new { error = "name is required" });
            }

            var created = await students.AddAsync(input);
            return Results.Created($"/students/{created.Id}", created);
        });

        return app;
    }
}

/// <summary>Body of <c>POST /students</c>.</summary>
/// <param name="Name">Name of the new student.</param>
/// <param name="Grade">Grade of the new student.</param>
public sealed record NewStudent(string Name, int Grade);
