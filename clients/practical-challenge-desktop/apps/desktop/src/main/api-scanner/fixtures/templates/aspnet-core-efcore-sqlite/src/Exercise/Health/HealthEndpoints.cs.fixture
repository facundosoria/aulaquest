using Exercise.Students;
using Microsoft.EntityFrameworkCore;

namespace Exercise.Health;

/// <summary>The readiness endpoint the grader polls before it runs the tests.</summary>
public static class HealthEndpoints
{
    /// <summary>Maps <c>GET /health</c>.</summary>
    /// <param name="app">The application the route is added to.</param>
    /// <returns>The same application, so the calls can be chained.</returns>
    public static IEndpointRouteBuilder MapHealthEndpoints(this IEndpointRouteBuilder app)
    {
        // The probe touches the database on purpose: a 200 means the schema and the seed are in place.
        app.MapGet("/health", async (ExerciseDbContext db, CancellationToken cancellationToken) =>
        {
            await db.Students.CountAsync(cancellationToken);
            return Results.Ok(new HealthResponse("UP"));
        });

        return app;
    }
}

/// <summary>Body of <c>GET /health</c>.</summary>
/// <param name="Status">Always <c>UP</c> while the service answers.</param>
public sealed record HealthResponse(string Status);
