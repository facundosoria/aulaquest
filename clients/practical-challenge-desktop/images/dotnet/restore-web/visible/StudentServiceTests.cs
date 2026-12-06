using Exercise.Students;
using Microsoft.VisualStudio.TestTools.UnitTesting;

[assembly: DoNotParallelize]

namespace Exercise.Visible;

/// <summary>
/// Public tests of the exercise. They describe the required behavior and they fail on the starter because the
/// starter ignores the prefix on purpose.
/// </summary>
[TestClass]
public sealed class StudentServiceTests
{
    private static readonly string[] Everyone =
    [
        "Ada Lovelace",
        "Alan Turing",
        "Grace Hopper",
        "Linus Torvalds",
        "Margaret Hamilton",
    ];

    private readonly StudentService students = new(new StudentRoster());

    [TestMethod]
    public async Task AnEmptyPrefixReturnsEveryStudentOrderedByName()
    {
        var names = await students.NamesStartingWithAsync(string.Empty);
        CollectionAssert.AreEqual(Everyone, names.ToArray());
    }

    [TestMethod]
    public async Task APrefixSelectsTheNamesThatStartWithIt()
    {
        var names = await students.NamesStartingWithAsync("A");
        CollectionAssert.AreEqual(new[] { "Ada Lovelace", "Alan Turing" }, names.ToArray());
    }

    [TestMethod]
    public async Task ThePrefixIgnoresCase()
    {
        var names = await students.NamesStartingWithAsync("gRa");
        CollectionAssert.AreEqual(new[] { "Grace Hopper" }, names.ToArray());
    }
}
