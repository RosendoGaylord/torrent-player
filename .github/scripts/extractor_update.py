"""Plan a pinned NewPipeExtractor update from an official stable GitHub release."""
import json
import os
from pathlib import Path
import re
import sys

PIN = re.compile(r"^cinetor\.extractorVersion=([^\r\n]+)$", re.MULTILINE)
TAG = re.compile(r"v(0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8})")


def version(tag):
    match = TAG.fullmatch(tag)
    if not match:
        raise ValueError("Expected a stable vX.Y.Z tag")
    return tuple(map(int, match.groups()))


def plan(properties, release):
    pins = PIN.findall(properties)
    if len(pins) != 1:
        raise ValueError("Expected one extractor pin")
    current = version(pins[0])
    if release["draft"] is not False or release["prerelease"] is not False:
        return None
    tag = release["tag_name"]
    if version(tag) <= current:
        return None
    return tag, PIN.sub("cinetor.extractorVersion=" + tag, properties)


def self_test():
    original = "other=unchanged\ncinetor.extractorVersion=v0.9.9\n"
    stable = dict(tag_name="v0.10.0", draft=False, prerelease=False)
    tag, updated = plan(original, stable)
    assert tag == "v0.10.0" and updated == original.replace("v0.9.9", tag)
    assert plan(updated, stable) is None
    for overrides in [dict(draft=True), dict(prerelease=True), dict(tag_name="v0.9.8")]:
        assert plan(original, {**stable, **overrides}) is None
    for text, bad in [(original, "v1.2.3-rc1"), (original, "v1.2.3\nx=1"),
                      (original, "v1.2.3/xx"), ("", tag), (original * 2, tag)]:
        try:
            plan(text, dict(stable, tag_name=bad))
        except ValueError:
            continue
        raise AssertionError("Unsafe pin or tag accepted")


if __name__ == "__main__":
    self_test()
    if len(sys.argv) == 2:
        path = Path("android/gradle.properties")
        release = json.loads(Path(sys.argv[1]).read_text())
        change = plan(path.read_text(), release)
        if change:
            tag, content = change
            path.write_text(content)
            with open(os.environ["GITHUB_OUTPUT"], "a") as output:
                print("tag=" + tag, file=output)
            print("Candidate", tag)
        else:
            print("No newer stable extractor release")
