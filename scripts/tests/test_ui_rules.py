"""Coverage must be identical on Windows and case-sensitive CI filesystems."""
import csv
import importlib.util
from pathlib import Path
import unittest
from unittest.mock import patch


ROOT = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location("ui_rules", ROOT / "scripts/check_ui_rules.py")
RULES = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(RULES)


class CaseSensitivePath(type(Path())):
    def __lt__(self, other):
        return self.as_posix() < other.as_posix()


class UiCoverageTest(unittest.TestCase):
    def test_coverage_matches_when_filesystem_sorts_case_sensitively(self):
        with patch.object(RULES, "BASE", CaseSensitivePath(RULES.BASE)):
            rows, errors = RULES.collect()
        self.assertEqual(errors, [])
        with RULES.COVERAGE.open(encoding="utf-8-sig", newline="") as source:
            existing = list(csv.DictReader(source))
        expected = [{key: str(value) for key, value in row.items()} for row in rows]
        self.assertEqual(existing, expected)


if __name__ == "__main__":
    unittest.main()
