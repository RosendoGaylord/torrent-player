"""Create only an extractor pin + versionCode candidate, never update a ref in place."""
import os
from pathlib import Path
import re
import subprocess
from extractor_update import version

GRADLE = "android/app/build.gradle.kts"
PROPERTIES = "android/gradle.properties"
CODE = re.compile(r"^        versionCode = ([1-9][0-9]{0,9})$", re.M)


def git(*args):
    return subprocess.check_output(["git", *args], text=True).strip()


def main():
    tag = os.environ["TAG"]
    version(tag)
    base = os.environ["GITHUB_SHA"]
    if git("rev-parse", "HEAD") != base:
        raise ValueError("Unexpected base")
    original = Path(GRADLE).read_text()
    current, = CODE.findall(original)
    refs = git("ls-remote", "--heads", "origin", "refs/heads/cinetor/extractor-*")
    prefix = "refs/heads/cinetor/extractor-"
    highest = int(current)
    existing = []
    for row in refs.splitlines():
        sha, ref = row.split("\t")
        match = re.fullmatch(r"v[0-9]+\.[0-9]+\.[0-9]+-build-([1-9][0-9]{0,9})", ref[len(prefix):])
        if match:
            code = int(match[1])
            highest = max(highest, code)
            if ref == f"{prefix}{tag}-build-{code}":
                existing.append((sha, code))
    if existing:
        if os.environ["GITHUB_EVENT_NAME"] != "workflow_dispatch":
            print("Already proposed", tag)
            return
        (sha, code), = existing
        if code != highest or code <= int(current):
            raise ValueError("Stale candidate")
    else:
        code = highest + 1
    if code > 2_100_000_000:
        raise ValueError("Version code exhausted")
    Path(GRADLE).write_text(CODE.sub(f"        versionCode = {code}", original))
    git("add", GRADLE, PROPERTIES)
    if set(git("diff", "--cached", "--name-only").splitlines()) != {GRADLE, PROPERTIES}:
        raise ValueError("Unexpected staged changes")
    if existing:
        git("fetch", "--depth=1", "origin", sha)
        if git("write-tree") != git("rev-parse", sha + "^{tree}"):
            raise ValueError("Existing proposal differs from expected tree")
    else:
        git("config", "user.name", "github-actions[bot]")
        git("config", "user.email", "41898282+github-actions[bot]@users.noreply.github.com")
        git("commit", "-m", f"Test NewPipeExtractor {tag} in CineTor v{code}")
        sha = git("rev-parse", "HEAD")
        git("push", "origin", f"HEAD:{prefix}{tag}-build-{code}")
    with open(os.environ["GITHUB_OUTPUT"], "a") as output:
        print("sha=" + sha, file=output)
        print("code=" + str(code), file=output)


if __name__ == "__main__":
    main()
