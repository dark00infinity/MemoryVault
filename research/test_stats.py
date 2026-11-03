"""Checks for stats.py: python -m unittest research/test_stats.py (from the repository root, or run it in research/)."""
import json
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import stats  # noqa: E402


def write_jsonl(rows):
    handle = tempfile.NamedTemporaryFile("w", suffix=".jsonl", delete=False, encoding="utf-8")
    for r in rows:
        handle.write(json.dumps(r) + "\n")
    handle.close()
    return handle.name


class WilsonTest(unittest.TestCase):
    def test_35_of_41_is_wide(self):
        lo, hi = stats.wilson(35, 41)
        self.assertAlmostEqual(lo, 0.716, places=2)
        self.assertAlmostEqual(hi, 0.931, places=2)

    def test_edges_stay_inside_zero_and_one(self):
        self.assertEqual(stats.wilson(0, 0), (0.0, 1.0))
        lo, hi = stats.wilson(10, 10)
        self.assertLessEqual(hi, 1.0)
        self.assertGreater(lo, 0.6)
        lo, hi = stats.wilson(0, 10)
        self.assertEqual(lo, 0.0)

    def test_more_questions_narrow_the_interval(self):
        small = stats.wilson(85, 100)
        large = stats.wilson(850, 1000)
        self.assertLess(large[1] - large[0], small[1] - small[0])


class McNemarTest(unittest.TestCase):
    def test_six_fixed_and_none_broken_is_p_031(self):
        # The roadmap's arithmetic: with 35 of 41 right, fixing all six wrong ones and breaking none gives p = 0.031.
        self.assertAlmostEqual(stats.mcnemar(0, 6), 0.03125, places=5)

    def test_no_disagreement_is_not_significant(self):
        self.assertEqual(stats.mcnemar(0, 0), 1.0)

    def test_symmetric(self):
        self.assertEqual(stats.mcnemar(2, 7), stats.mcnemar(7, 2))


class FilesTest(unittest.TestCase):
    def test_reads_jsonl_and_the_old_format(self):
        new = write_jsonl([{"id": "a", "group": "g", "correct": True, "question": "q1"}, {"id": "b", "group": "g", "correct": False, "question": "q2"}])
        old = tempfile.NamedTemporaryFile("w", suffix=".json", delete=False, encoding="utf-8")
        json.dump([{"question": "q1", "ok": True}], old)
        old.close()
        self.assertEqual(stats.load(new), {"a": True, "b": False})
        self.assertEqual(stats.load(old.name), {"q1": True})

    def test_compare_counts_the_disagreements(self):
        a = write_jsonl([{"id": str(i), "group": "g", "correct": i < 5, "question": str(i)} for i in range(10)])
        b = write_jsonl([{"id": str(i), "group": "g", "correct": i >= 3, "question": str(i)} for i in range(10)])
        n, ca, cb, only_a, only_b, _, _, p = stats.compare(a, b)
        self.assertEqual((n, ca, cb, only_a, only_b), (10, 5, 7, 3, 5))
        self.assertAlmostEqual(p, stats.mcnemar(3, 5))

    def test_freeze_core_spreads_over_groups_and_skips_failures(self):
        rows = [{"id": f"x{i:02d}", "group": "big", "correct": True, "question": "q"} for i in range(30)]
        rows += [{"id": f"y{i:02d}", "group": "small", "correct": True, "question": "q"} for i in range(3)]
        rows += [{"id": "bad", "group": "small", "correct": False, "question": "q"}]
        path = write_jsonl(rows)
        import io
        import contextlib
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            stats.freeze_core([path], n=10)
        ids = [line.split()[0] for line in out.getvalue().splitlines() if not line.startswith("#")]
        self.assertEqual(len(ids), 10)
        self.assertNotIn("bad", ids)
        # the small group is fully represented before the big one fills the rest
        self.assertEqual(sum(1 for i in ids if i.startswith("y")), 3)


if __name__ == "__main__":
    unittest.main()


class LongDocReportTest(unittest.TestCase):
    def rows(self, flags):
        return [
            {"id": f"q{i}", "set": "longdoc", "group": "x", "correct": ok, "question": f"q{i}", "tags": {"cut": "PAST_CUT" if i < 4 else "FITS"}}
            for i, ok in enumerate(flags)
        ]

    def test_compare_pairs_on_id_and_groups_by_tag(self):
        import longdoc_report as report
        a = write_jsonl(self.rows([False, False, False, True, True, True]))
        b = write_jsonl(self.rows([True, True, False, True, True, True]))
        pairs = report._paired(report.read(a), report.read(b))
        self.assertEqual(len(pairs), 6)
        past = [(x, y) for x, y in pairs if x["tags"]["cut"] == "PAST_CUT"]
        self.assertEqual(sum(x["correct"] for x, _ in past), 1)
        self.assertEqual(sum(y["correct"] for _, y in past), 3)
        self.assertEqual({"PAST_CUT", "FITS"}, set(report.groups(report.read(a), "cut")))
