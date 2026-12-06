namespace Exercise.Health;

/// <summary>The readiness endpoint the grader polls before it runs the tests.</summary>
public static class HealthEndpoints
{
    /// <summary>Maps <c>GET /health</c>.</summary>
    /// <param name="app">The application the route is added to.</param>
    /// <returns>The same application, so the calls can be chained.</returns>
    public static IEndpointRouteBuilder MapHealthEndpoints(this IEndpointRouteBuilder app)
    {
        app.MapGet("/health", () => Results.Ok(new HealthResponse("UP")));
        return app;
    }
}

/// <summary>Body of <c>GET /health</c>.</summary>
/// <param name="Status">Always <c>UP</c> while the service answers.</param>
public sealed record HealthResponse(string Status);
