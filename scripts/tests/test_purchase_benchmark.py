from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from purchase_benchmark import validate_metrics, LIMIT_MS
import search_benchmark

RUN_ID = "3f1d2c4b-5a6e-4f70-8a9b-0c1d2e3f4a5b"


def metrics(elapsed=100.0):
    rows = [dict(elapsed_ms=elapsed) for _ in range(30)]
    return dict(run_id=RUN_ID, target_package="com.bendourthe.milestone.benchmark", debuggable=False, complete=True,
                scenario_contract="purchase-input-to-result-v1", owned_instances=100, manual_instances=80, connected_instances=20,
                offers=2000, compared_cards=100, samples=30, warmups=3, limit_ms=200, frame_clock="Android Choreographer",
                p95_ms=elapsed, minimum_ms=elapsed, maximum_ms=elapsed, observations=rows)


class PurchaseBenchmarkMetricsTest(unittest.TestCase):
    def test_a_complete_result_within_the_limit_passes(self):
        self.assertEqual(RUN_ID, validate_metrics(metrics(), RUN_ID)["run_id"])

    def test_p95_is_the_29th_of_30_sorted_samples_and_must_be_at_most_200(self):
        value = metrics()
        for index, row in enumerate(value["observations"]):
            row["elapsed_ms"] = float(index * 10)
        value.update(p95_ms=280.0, minimum_ms=0.0, maximum_ms=290.0)
        with self.assertRaisesRegex(ValueError, "exceeds 200 ms"):
            validate_metrics(value, RUN_ID)
        edge = metrics(float(LIMIT_MS))
        self.assertEqual(200.0, validate_metrics(edge, RUN_ID)["p95_ms"])

    def test_missing_malformed_or_changed_workload_never_passes(self):
        for change in (dict(offers=1999), dict(samples=29), dict(debuggable=True), dict(complete=False), dict(run_id="other"),
                       dict(owned_instances="100"), dict(scenario_contract="query-to-visible-v1")):
            value = metrics()
            value.update(change)
            with self.assertRaises(ValueError, msg=str(change)):
                validate_metrics(value, RUN_ID)
        value = metrics()
        value["observations"] = value["observations"][:29]
        with self.assertRaisesRegex(ValueError, "all 30"):
            validate_metrics(value, RUN_ID)
        value = metrics()
        value["observations"][0]["elapsed_ms"] = float("nan")
        with self.assertRaises(ValueError):
            validate_metrics(value, RUN_ID)
        value = metrics()
        value["p95_ms"] = 1.0
        with self.assertRaisesRegex(ValueError, "p95_ms does not match"):
            validate_metrics(value, RUN_ID)
        with self.assertRaises(ValueError):
            validate_metrics([], RUN_ID)

    def test_the_search_benchmark_contract_is_unchanged(self):
        self.assertEqual("com.bendourthe.milestone.benchmark", search_benchmark.TARGET)
        self.assertEqual(30, len(search_benchmark.CASES))


if __name__ == "__main__":
    unittest.main()
