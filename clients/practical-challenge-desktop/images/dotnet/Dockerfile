# Supply an approved .NET 10.0.401 SDK image pinned by digest. No mutable default.
ARG BASE_IMAGE
FROM ${BASE_IMAGE}
ARG BASE_IMAGE
ENV DOTNET_CLI_TELEMETRY_OPTOUT=1 \
    DOTNET_CLI_UI_LANGUAGE=en-US \
    DOTNET_NOLOGO=1 \
    NUGET_PACKAGES=/opt/tpi/nuget
USER root
WORKDIR /opt/tpi/restore
COPY restore/ ./
# ASP.NET Core web stacks: the pinned base template of the C# HTTP_SERVICE component. Its packages
# (Microsoft.AspNetCore.OpenApi, Swashbuckle.AspNetCore.SwaggerUI, Microsoft.OpenApi) are not in the
# test cache and the challenge runs with egress NONE, so this restore is what lets a plain
# `dotnet build`/`dotnet test` restore offline for the aspnet-core stack.
COPY restore-web/ /opt/tpi/restore-web/
# EF Core SQLite web stack: the pinned base template of the C# HTTP_SERVICE component when it is
# composed with a database. Its packages (Microsoft.EntityFrameworkCore.Sqlite and the EF Core 10 /
# SQLitePCLRaw graph it drags in) are not in the test cache and the challenge runs with egress NONE,
# so this restore is what lets a plain `dotnet build`/`dotnet test` restore offline for the
# aspnet-core-efcore-sqlite stack.
COPY restore-web-ef/ /opt/tpi/restore-web-ef/
RUN case "$BASE_IMAGE" in *@sha256:*) ;; *) echo 'BASE_IMAGE must be pinned by digest' >&2; exit 1 ;; esac \
 && test "$(dotnet --version)" = "10.0.401" \
 && dotnet restore visible/VisibleTests.csproj --locked-mode --configfile NuGet.Config \
 && dotnet restore /opt/tpi/restore-web/visible/VisibleTests.csproj --locked-mode --configfile /opt/tpi/restore-web/NuGet.Config \
 && dotnet restore /opt/tpi/restore-web-ef/visible/VisibleTests.csproj --locked-mode --configfile /opt/tpi/restore-web-ef/NuGet.Config \
 && (getent group 1000 >/dev/null || groupadd --gid 1000 student) \
 && (getent passwd 1000 >/dev/null || useradd --uid 1000 --gid 1000 --create-home --home-dir /home/tpi student) \
 && chmod -R a+rX /opt/tpi/nuget \
 && mkdir -p /workspace \
 && chown 1000:1000 /workspace
USER 1000:1000
WORKDIR /workspace
ENTRYPOINT []
CMD ["dotnet", "--info"]
