#!/usr/bin/env python3
"""Build and start the disposable #11467 platform without editing sibling repos."""
import argparse
import base64
import hashlib
import os
from pathlib import Path
import secrets
import shutil
import subprocess
import time


ROOT = Path(__file__).resolve().parents[1]


def market_source_digest(root=ROOT):
    digest = hashlib.sha256()
    paths = [root / "pom.xml", *(p for p in (root / "src/main").rglob("*") if p.is_file())]
    for path in sorted(paths):
        digest.update(str(path.relative_to(root)).encode() + b"\0" + path.read_bytes())
    return digest.hexdigest()


def command(args, *, cwd=None, data=None, timeout=600, capture=False):
    result = subprocess.run(args, cwd=cwd, input=data, text=True,
                            capture_output=capture, timeout=timeout)
    if result.returncode:
        raise RuntimeError(f"Command failed: {args[0]} ({result.returncode})")
    return result.stdout.strip() if capture else None


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--course-source", type=Path, required=True)
    parser.add_argument("--accounting-image", required=True)
    parser.add_argument("--runtime", type=Path, required=True)
    parser.add_argument("--engine-source", type=Path)
    parser.add_argument("--llm-source", type=Path)
    parser.add_argument("--skip-build", action="store_true", help="Reuse the revision-tagged images already built")
    args = parser.parse_args()
    if bool(args.engine_source) != bool(args.llm_source):
        parser.error("Archive validation requires both --engine-source and --llm-source")
    runtime = args.runtime.resolve()
    runtime.mkdir(mode=0o700, parents=True, exist_ok=True)
    os.chmod(runtime, 0o700)
    course = args.course_source.resolve()
    market_revision = command(["git", "rev-parse", "HEAD"], cwd=ROOT, capture=True)
    course_revision = command(["git", "rev-parse", "HEAD"], cwd=course, capture=True)
    source_digest = market_source_digest()
    command(["git", "diff", "--exit-code", "HEAD", "--", "src/main", "pom.xml"], cwd=course)
    labels = command(["podman", "image", "inspect", args.accounting_image,
                      "--format", '{{index .Labels "org.opencontainers.image.revision"}}'], capture=True)
    if not labels or labels == "<no value>":
        raise RuntimeError("Accounting image needs an immutable source revision label")
    env_path = runtime / ".env"
    if not env_path.exists():
        values = {"E2E_RUNTIME_DIR": str(runtime),
                  "E2E_TOTP_KEY": base64.b64encode(secrets.token_bytes(32)).decode()}
        for service in ("MARKET", "COURSE", "ACCOUNTING"):
            values[f"E2E_{service}_SECRET"] = secrets.token_urlsafe(24)
    else:
        values = dict(line.split("=", 1) for line in env_path.read_text().splitlines() if line)
        if values["E2E_RUNTIME_DIR"] != str(runtime):
            raise RuntimeError("Runtime directory does not match its environment file")
    for key, image in {"MARKET_IMAGE": f"localhost/tpi-market:real-11467-{market_revision[:12]}-{source_digest[:12]}",
                       "COURSE_IMAGE": f"localhost/tpi-course:real-11467-{course_revision[:12]}"}.items():
        if not args.skip_build or key not in values:
            values[key] = image
    values["ACCOUNTING_IMAGE"] = args.accounting_image
    sources = [("market", ROOT, market_revision, []), ("course", course, course_revision, [])]
    if args.engine_source:
        for name, source, options in (("engine", args.engine_source.resolve(), []),
                                       ("llm", args.llm_source.resolve(), ["-pl", "app", "-am"])):
            revision = command(["git", "rev-parse", "HEAD"], cwd=source, capture=True)
            command(["git", "diff", "--exit-code", "HEAD", "--", "src/main", "app/src/main", "app/pom.xml", "pom.xml"], cwd=source)
            if not args.skip_build or f"{name.upper()}_IMAGE" not in values:
                values[f"{name.upper()}_IMAGE"] = f"localhost/tpi-{name}:real-11467-{revision[:12]}"
            values.setdefault(f"E2E_{name.upper()}_SECRET", secrets.token_urlsafe(24))
            sources.append((name, source, revision, options))
    env_path.write_text("".join(f"{k}={v}\n" for k, v in values.items()))
    os.chmod(env_path, 0o600)
    keys = runtime / "keys"
    (keys / "jwks").mkdir(parents=True, exist_ok=True)
    if not (keys / "jwt-private.pem").exists():
        command(["openssl", "genpkey", "-algorithm", "RSA", "-pkeyopt", "rsa_keygen_bits:2048",
                 "-out", str(keys / "jwt-private.pem")], capture=True)
        command(["openssl", "rsa", "-in", str(keys / "jwt-private.pem"), "-pubout",
                 "-out", str(keys / "jwks/dev.pem")], capture=True)
    for path in [keys, *keys.rglob("*")]:
        path.chmod(0o755 if path.is_dir() else 0o444)
    if args.skip_build:
        for name, _, revision, _ in sources:
            actual = command(["podman", "image", "inspect", values[name.upper() + "_IMAGE"],
                              "--format", '{{index .Labels "org.opencontainers.image.revision"}}'], capture=True)
            if actual != revision:
                raise RuntimeError(f"The cached {name} image does not match the selected source revision")
            if name == "market":
                actual_digest = command(["podman", "image", "inspect", values["MARKET_IMAGE"],
                                         "--format", '{{index .Labels "io.tpi.source.sha256"}}'], capture=True)
                if actual_digest != source_digest:
                    raise RuntimeError("The cached Market image does not match the current production sources")
    for name, source, revision, options in ([] if args.skip_build else sources):
        log = runtime / f"{name}-build.log"
        with log.open("w") as output:
            subprocess.run(["mvn", "-B", *options, "-Dmaven.test.skip=true", "package"], cwd=source,
                           stdout=output, stderr=subprocess.STDOUT, timeout=900, check=True)
        context = runtime / name
        context.mkdir(exist_ok=True)
        if name == "llm":
            jars = list((source / "app/target").glob("*.jar"))
        elif name == "engine":
            jars = list((source / "target").glob("tpi-engine-challenge-*.jar"))
        else:
            jars = list((source / "target").glob(f"tpi-{name}-*.jar"))
        if len(jars) != 1:
            raise RuntimeError(f"Expected exactly one application jar for {name}")
        shutil.copyfile(jars[0], context / "app.jar")
        (context / "Dockerfile").write_text('FROM docker.io/library/eclipse-temurin:21-jre-alpine\nCOPY app.jar /app.jar\nENTRYPOINT ["java","-jar","/app.jar"]\n')
        labels = ["--label", f"org.opencontainers.image.revision={revision}"]
        if name == "market":
            labels += ["--label", f"io.tpi.source.sha256={source_digest}"]
        command(["podman", "build", *labels, "-t", values[name.upper() + "_IMAGE"], str(context)])
    compose = ["docker", "compose", "--env-file", str(env_path), "-f",
               str(ROOT / ".compose/docker-compose.auction-platform.yml")]
    if args.engine_source:
        compose += ["-f", str(ROOT / ".compose/docker-compose.auction-platform-archive.yml")]
    command([*compose, "config", "--quiet"])
    command([*compose, "up", "-d", "postgres", "mysql", "redis", "kafka", "eureka"])
    command([*compose, "up", "-d", "kafka-setup"])
    command([*compose, "wait", "kafka-setup"])
    for service, command_args in (
        ("mysql", ["mysql", "-uroot", "-plocal-e2e-only", "-e", "CREATE DATABASE IF NOT EXISTS users; CREATE DATABASE IF NOT EXISTS accounting;"]),
        ("postgres", ["psql", "-U", "e2e", "-d", "market", "-At", "-c", "SELECT 1;"])
    ):
        for _ in range(45):
            try:
                command(["podman", "exec", f"market-real-e2e-{service}-1", *command_args], capture=True, timeout=10)
                break
            except RuntimeError:
                time.sleep(2)
        else:
            raise RuntimeError(service + " database did not become ready")
    exists = command(["podman", "exec", "market-real-e2e-postgres-1", "psql", "-U", "e2e", "-d", "market",
                      "-At", "-c", "SELECT 1 FROM pg_database WHERE datname='course';"], capture=True)
    migrations = sorted((course / "src/main/resources/db/migration").glob("V*__*.sql"),
                        key=lambda p: int(p.name.split("__")[0][1:]))
    schema = "\n".join(path.read_text() for path in migrations)
    fingerprint = hashlib.sha256(schema.encode()).hexdigest()
    marker = runtime / "course-schema.sha256"
    if not exists:
        command(["podman", "exec", "market-real-e2e-postgres-1", "psql", "-U", "e2e", "-d", "market",
                 "-c", "CREATE DATABASE course;"], capture=True)
        command(["podman", "exec", "-i", "market-real-e2e-postgres-1", "psql", "-U", "e2e", "-d", "course",
                 "-v", "ON_ERROR_STOP=1", "--single-transaction"], data=schema, capture=True)
        marker.write_text(fingerprint)
    elif not marker.exists() or marker.read_text() != fingerprint:
        raise RuntimeError("Existing course database has no matching schema fingerprint; use a clean disposable stack")
    command(["podman", "exec", "-i", "market-real-e2e-postgres-1", "psql", "-U", "e2e", "-d", "course",
             "-v", "ON_ERROR_STOP=1"], data=(ROOT / ".compose/auction-platform-course-seed.sql").read_text(), capture=True)
    extra_services = []
    if args.engine_source:
        exists = command(["podman", "exec", "market-real-e2e-postgres-1", "psql", "-U", "e2e", "-d", "market",
                          "-At", "-c", "SELECT 1 FROM pg_database WHERE datname='engine';"], capture=True)
        if not exists:
            command(["podman", "exec", "market-real-e2e-postgres-1", "psql", "-U", "e2e", "-d", "market",
                     "-c", "CREATE DATABASE engine;"], capture=True)
        command([*compose, "up", "-d", "llm-db"])
        extra_services = ["engine-challenge-service", "llm-service"]
    command([*compose, "up", "-d", "users-service", "api-gateway", "course-service", "accounting-service", "market-service", *extra_services])
    print("Platform started. Run scripts/verify-auction-platform-e2e.py with this --runtime.")


if __name__ == "__main__":
    main()
