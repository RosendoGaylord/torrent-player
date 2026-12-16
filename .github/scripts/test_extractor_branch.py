"""Offline test of candidate creation, version allocation and safe retries."""
from pathlib import Path
import os
import subprocess
import tempfile
import unittest

SCRIPT = Path(__file__).resolve().with_name("extractor_branch.py")


class CandidateTest(unittest.TestCase):
    def test_isolated_candidates(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            repo = root / "work"
            repo.mkdir()
            output = root / "out"

            def git(*args):
                return subprocess.check_output(["git", *args], cwd=repo, text=True).strip()

            def run(tag, dispatch=False, success=True):
                git("reset", "--hard", base)
                props.write_text("cinetor.extractorVersion=" + tag + "\n")
                output.write_text("")
                env = dict(os.environ, GITHUB_OUTPUT=str(output), GITHUB_SHA=base, TAG=tag,
                           GITHUB_EVENT_NAME="workflow_dispatch" if dispatch else "schedule")
                result = subprocess.run(["python3", str(SCRIPT)], cwd=repo, env=env,
                                        capture_output=True, text=True)
                self.assertEqual(result.returncode == 0, success, result.stderr)
                return dict(row.split("=", 1) for row in output.read_text().splitlines())

            git("init", "-q", "-b", "default")
            git("init", "-q", "--bare", str(root / "remote"))
            git("remote", "add", "origin", str(root / "remote"))
            props = repo / "android/gradle.properties"
            gradle = repo / "android/app/build.gradle.kts"
            gradle.parent.mkdir(parents=True)
            props.write_text("cinetor.extractorVersion=v0.27.1\n")
            gradle.write_text("        versionCode = 180\n")
            git("add", "android")
            git("-c", "user.name=test", "-c", "user.email=test@example.org", "commit", "-qm", "base")
            git("push", "-q", "origin", "default")
            base = git("rev-parse", "HEAD")
            git("checkout", "--detach", "-q", base)
            first = run("v0.28.0")
            self.assertEqual(first["code"], "181")
            self.assertEqual(run("v0.28.0"), {})
            self.assertEqual(run("v0.28.0", dispatch=True), first)
            self.assertEqual(run("v0.29.0")["code"], "182")
            run("v0.28.0", dispatch=True, success=False)
            self.assertEqual(git("rev-parse", "origin/default"), base)
            self.assertEqual(git("rev-parse", "origin/cinetor/extractor-v0.28.0-build-181"), first["sha"])


if __name__ == "__main__":
    unittest.main()
