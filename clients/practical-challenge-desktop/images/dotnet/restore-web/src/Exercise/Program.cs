using Exercise.Health;
using Exercise.Students;

var builder = WebApplication.CreateBuilder(args);

// This variant has no database: the roster is one in-memory object, created with the process.
builder.Services.AddSingleton<StudentRoster>();
builder.Services.AddSingleton<StudentService>();

// The OpenAPI document is generated from the endpoints and the types they use, so a route you add is documented
// without a second file to keep in step.
builder.Services.AddOpenApi();

var app = builder.Build();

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
