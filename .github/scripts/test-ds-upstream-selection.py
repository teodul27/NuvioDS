import json
import pathlib
import subprocess
import unittest


ROOT = pathlib.Path(__file__).resolve().parents[2]
SELECTOR = ROOT / ".github/scripts/select-ds-upstream.jq"


def release(tag, published, prerelease, draft=False):
    return {
        "tag_name": tag,
        "published_at": published,
        "prerelease": prerelease,
        "draft": draft,
    }


def select(pages, channel):
    return subprocess.run(
        ["jq", "-f", str(SELECTOR), "--arg", "channel", channel],
        input=json.dumps(pages),
        text=True,
        capture_output=True,
        check=False,
    )


class UpstreamSelectionTest(unittest.TestCase):
    def test_beta_precedes_newer_stable_and_searches_all_pages(self):
        result = select([
            [release("1.2.0", "2027-01-03T00:00:00Z", False)],
            [release("1.1.0-beta.1", "2027-01-01T00:00:00Z", True),
             release("1.1.0-beta.2", "2027-01-02T00:00:00Z", True)],
        ], "beta")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(json.loads(result.stdout), {"tag": "1.1.0-beta.2", "channel": "beta"})

    def test_stable_fallback_excludes_drafts_unpublished_and_non_beta_prereleases(self):
        result = select([[
            release("1.2.0-beta.1", None, True),
            release("1.3.0-beta.1", "2027-01-05T00:00:00Z", True, draft=True),
            release("1.3.0-rc.1", "2027-01-04T00:00:00Z", True),
            release("1.1.0", "2027-01-01T00:00:00Z", False),
            release("1.2.0", "2027-01-02T00:00:00Z", False),
        ]], "stable")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(json.loads(result.stdout), {"tag": "1.2.0", "channel": "stable"})

    def test_missing_channel_returns_null(self):
        result = select([[release("1.2.0-beta.1", None, True)]], "beta")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIsNone(json.loads(result.stdout))

    def test_unknown_channel_is_an_error(self):
        self.assertNotEqual(select([[]], "unknown").returncode, 0)

    def test_v_prefixed_stable_tags_are_accepted(self):
        result = select([[release("v1.2.0", "2027-01-02T00:00:00Z", False)]], "stable")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(json.loads(result.stdout), {"tag": "v1.2.0", "channel": "stable"})


if __name__ == "__main__":
    unittest.main()
