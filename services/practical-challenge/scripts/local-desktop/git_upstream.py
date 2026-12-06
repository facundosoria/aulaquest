#!/usr/bin/env python3
"""Local Smart HTTP Git upstream for desktop testing (dev only, NOT for production).

Serves bare repositories under a root directory through `git http-backend`.
The first request for /<name>.git creates it as a bare clone of a tiny seed
repository (a few KB, well under the 512 KiB VM channel frame). No auth.

Usage: git_upstream.py [port] [root_dir]   (defaults: 8096, /tmp/tpi-local-git)
"""
import json
import os
import re
import subprocess
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8096
ROOT = os.path.abspath(sys.argv[2] if len(sys.argv) > 2 else "/tmp/tpi-local-git")
SEED = os.path.join(ROOT, "_seed_java.git")
NAME = re.compile(r"^/([A-Za-z0-9._-]+)\.git(/.*)?$")


POM = """<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
  <modelVersion>4.0.0</modelVersion>
  <groupId>demo</groupId>
  <artifactId>challenge</artifactId>
  <version>1.0</version>
  <properties>
    <maven.compiler.release>21</maven.compiler.release>
    <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
  </properties>
  <dependencies>
    <dependency>
      <groupId>org.junit.jupiter</groupId>
      <artifactId>junit-jupiter</artifactId>
      <version>5.11.0</version>
      <scope>test</scope>
    </dependency>
  </dependencies>
  <build>
    <plugins>
      <plugin>
        <groupId>org.apache.maven.plugins</groupId>
        <artifactId>maven-compiler-plugin</artifactId>
        <version>3.13.0</version>
        <configuration>
          <release>${maven.compiler.release}</release>
        </configuration>
      </plugin>
      <plugin>
        <groupId>org.apache.maven.plugins</groupId>
        <artifactId>maven-surefire-plugin</artifactId>
        <version>3.5.2</version>
      </plugin>
    </plugins>
  </build>
</project>
"""

SOLUTION = """package demo;

import java.util.Arrays;

public final class Solution {
    private Solution() {
    }

    /** Returns the values in ascending order. */
    public static int[] solve(int[] values) {
        int[] copy = Arrays.copyOf(values, values.length);
        Arrays.sort(copy);
        return copy;
    }
}
"""

SOLUTION_TEST = """package demo;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.junit.jupiter.api.Test;

class SolutionTest {
    @Test
    void sortsAscending() {
        assertArrayEquals(new int[] {1, 2, 3}, Solution.solve(new int[] {3, 1, 2}));
    }
}
"""


def git(*args, cwd=None):
    subprocess.run(["git", *args], cwd=cwd, check=True, stdout=subprocess.DEVNULL)


def ensure_seed():
    if os.path.isdir(SEED):
        return
    work = os.path.join(ROOT, "_seed_java_work")
    os.makedirs(work, exist_ok=True)
    git("init", "-b", "main", cwd=work)
    files = {
        "README.md": "# Demo challenge\n\nImplement `Solution.solve` so that the tests pass.\n"
                     "Seeded by scripts/local-desktop/git_upstream.py\n",
        "pom.xml": POM,
        "src/main/java/demo/Solution.java": SOLUTION,
        "src/test/java/demo/SolutionTest.java": SOLUTION_TEST,
    }
    for name, content in files.items():
        target = os.path.join(work, name)
        os.makedirs(os.path.dirname(target), exist_ok=True)
        with open(target, "w") as f:
            f.write(content)
    git("add", ".", cwd=work)
    git("-c", "user.name=seed", "-c", "user.email=seed@example.invalid",
        "commit", "-m", "chore: seed demo challenge", cwd=work)
    git("clone", "--bare", work, SEED)


def ensure_repo(name):
    path = os.path.join(ROOT, name + ".git")
    if not os.path.isdir(path):
        git("clone", "--bare", SEED, path)
        git("config", "http.receivepack", "true", cwd=path)
    return path


def tree_of(name, sha):
    """Text files of a commit as {path: content}; read-only, used by the demo backend to freeze a delivery."""
    path = ensure_repo(name)
    listing = subprocess.run(["git", "ls-tree", "-r", "-z", "--name-only", sha], cwd=path, check=True,
                             capture_output=True).stdout.decode("utf-8").split("\0")
    files = {}
    for entry in filter(None, listing):
        blob = subprocess.run(["git", "show", f"{sha}:{entry}"], cwd=path, check=True, capture_output=True).stdout
        files[entry] = blob.decode("utf-8", errors="replace")
    return files


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        sys.stderr.write("git-upstream: " + fmt % args + "\n")

    def read_body(self):
        if self.headers.get("Transfer-Encoding", "").lower() == "chunked":
            out = b""
            while True:
                size = int(self.rfile.readline().strip() or b"0", 16)
                if size == 0:
                    self.rfile.readline()
                    return out
                out += self.rfile.read(size)
                self.rfile.readline()
        return self.rfile.read(int(self.headers.get("Content-Length") or 0))

    def handle_any(self):
        path, _, query = self.path.partition("?")
        match = NAME.match(path)
        if not match:
            self.send_error(404)
            return
        tree = re.match(r"^/tpi-tree/([0-9a-f]{40})$", match.group(2) or "")
        if tree:
            payload = json.dumps(tree_of(match.group(1), tree.group(1))).encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(payload)))
            self.end_headers()
            self.wfile.write(payload)
            return
        ensure_repo(match.group(1))
        body = self.read_body()
        env = {
            "PATH": os.environ.get("PATH", ""),
            "GIT_PROJECT_ROOT": ROOT,
            "GIT_HTTP_EXPORT_ALL": "1",
            "REQUEST_METHOD": self.command,
            "PATH_INFO": path,
            "QUERY_STRING": query,
            "CONTENT_TYPE": self.headers.get("Content-Type", ""),
            "CONTENT_LENGTH": str(len(body)),
            "REMOTE_USER": "demo",
            "REMOTE_ADDR": "127.0.0.1",
            "HTTP_CONTENT_ENCODING": self.headers.get("Content-Encoding", ""),
        }
        proc = subprocess.run(["git", "http-backend"], input=body, env=env, capture_output=True)
        head, _, payload = proc.stdout.partition(b"\r\n\r\n")
        status, headers = 200, []
        for line in head.decode("latin-1").split("\r\n"):
            key, _, value = line.partition(":")
            if key.lower() == "status":
                status = int(value.strip().split()[0])
            elif key:
                headers.append((key, value.strip()))
        self.send_response(status)
        for key, value in headers:
            self.send_header(key, value)
        self.send_header("Content-Length", str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)

    do_GET = do_POST = handle_any


if __name__ == "__main__":
    os.makedirs(ROOT, exist_ok=True)
    ensure_seed()
    print("git upstream on http://127.0.0.1:%d root=%s" % (PORT, ROOT), flush=True)
    ThreadingHTTPServer(("127.0.0.1", PORT), Handler).serve_forever()
