using Exercise.Health;
using Exercise.Students;
using Microsoft.Data.Sqlite;
using Microsoft.EntityFrameworkCore;

var builder = WebApplication.CreateBuilder(args);

// SQLite keeps an in-memory database only while a connection to it stays open. This connection is created with
// the process and lives until the process stops, so every request sees the same database and nothing is written to
// disk: a restart begins from an empty database, seeded again from scratch.
builder.Services.AddSingleton(_ =>
{
    var connection = new SqliteConnection("Data Source=:memory:");
    connection.Open();
    return connection;
});

builder.Services.AddDbContext<ExerciseDbContext>((services, options) =>
    options.UseSqlite(services.GetRequiredService<SqliteConnection>()));

builder.Services.AddScoped<StudentRepository>();
builder.Services.AddScoped<StudentService>();

// The OpenAPI document is generated from the endpoints and the types they use, so a route you add is documented
// without a second file to keep in step.
builder.Services.AddOpenApi();

var app = builder.Build();

// The schema and the seed are created before the first request, so a 200 on /health means the data is ready.
using (var scope = app.Services.CreateScope())
{
    SeedData.Apply(scope.ServiceProvider.GetRequiredService<ExerciseDbContext>());
}

app.MapHealthEndpoints();
app.MapStudentEndpoints();

// /openapi/v1.json is the document; /swagger is the UI that reads it. Both paths are the ones the grading contract
// declares, so keep them if you move anything else around.
app.MapOpenApi();
app.UseSwaggerUI(options =>
{
    options.RoutePrefix = "swagger";
    options.SwaggerEndpoint("/openapi/v1.json", "Students exercise API");
});

app.Run();
