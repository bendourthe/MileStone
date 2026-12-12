"""Run the isolated optimized Purchase scenario and validate its result (plan v0.8.0 T018).

The Search benchmark (scripts/search_benchmark.py, query-to-visible-v1, 200 ms gate) is separate and unchanged. This
controller builds the same optimized benchmark APKs, runs only PurchaseBenchmarkTest with a fresh purchase_run_id, and
checks the exported result: 100 owned cards, 2,000 offers, 3 warmups, 30 samples and p95 at most 200 ms.
"""
from __future__ import annotations

import json
import math
import uuid

TARGET = "com.bendourthe.milestone.benchmark"
CONTROLLER = "com.bendourthe.milestone.searchbenchmark"
SERIAL = "emulator-5554"
TEST = "com.bendourthe.milestone.searchbenchmark.PurchaseBenchmarkTest"
LIMIT_MS = 200


def _number(value) -> float:
    if type(value) not in (int, float) or not math.isfinite(value) or value < 0:
        raise ValueError("Benchmark timing must be a finite nonnegative number")
    return float(value)


def validate_metrics(value: dict, run_id: str) -> dict:
    """The validated result, or ValueError naming what is wrong; a missing or malformed field never passes."""
    expected = dict(run_id=run_id, target_package=TARGET, debuggable=False, complete=True,
                    scenario_contract="purchase-input-to-result-v1", owned_instances=100, manual_instances=80,
                    connected_instances=20, offers=2000, samples=30, warmups=3, limit_ms=LIMIT_MS,
                    frame_clock="Android Choreographer")
    if not isinstance(value, dict):
        raise ValueError("Benchmark result must be a JSON object")
    for key, item in expected.items():
        if type(value.get(key)) is not type(item) or value[key] != item:
            raise ValueError(f"Benchmark field {key} is missing or does not match the workload")
    rows = value.get("observations")
    if not isinstance(rows, list) or len(rows) != 30 or not all(isinstance(r, dict) for r in rows):
        raise ValueError("Benchmark requires all 30 measured observations")
    elapsed = sorted(_number(r.get("elapsed_ms")) for r in rows)
    p95 = elapsed[math.ceil(len(elapsed) * .95) - 1]
    for key, actual in (("p95_ms", p95), ("minimum_ms", elapsed[0]), ("maximum_ms", elapsed[-1])):
        if not math.isclose(_number(value.get(key)), actual, abs_tol=1e-6):
            raise ValueError(f"Benchmark {key} does not match its observations")
    if p95 > LIMIT_MS:
        raise ValueError(f"Purchase input-to-result p95 {p95:.1f} ms exceeds {LIMIT_MS} ms")
    return value


def execute(run, gradle_step, emulator_boundary) -> dict:
    """Build, run once on the admitted emulator, export, clean up and validate; the Search benchmark is not touched."""
    emulator_boundary(run)
    build = gradle_step(run.args.platform, ":app:assembleBenchmark", ":searchBenchmark:assembleBenchmark")
    run.command(build.argv, build.timeout)
    run_id = str(uuid.uuid4())
    remote = f"/sdcard/Download/MileStonePurchaseProbe/purchase-{run_id}.json"
    task = gradle_step(run.args.platform, ":searchBenchmark:connectedBenchmarkAndroidTest",
                       f"-Pandroid.testInstrumentationRunnerArguments.class={TEST}",
                       f"-Pandroid.testInstrumentationRunnerArguments.purchase_run_id={run_id}")
    failure = None
    code, exported = 1, b""
    try:
        run.command(task.argv, task.timeout)
    except RuntimeError as error:
        failure = error
    finally:
        emulator_boundary(run)
        code, exported = run.raw(["adb", "-s", SERIAL, "exec-out", "cat", remote], 15)
        for command in (("adb", "-s", SERIAL, "shell", "am", "force-stop", TARGET),
                        ("adb", "-s", SERIAL, "shell", "am", "force-stop", CONTROLLER),
                        ("adb", "-s", SERIAL, "shell", "rm", "-f", remote)):
            run.command(command, 15)
    if failure is not None:
        raise failure
    if code != 0 or not exported:
        raise RuntimeError("Fresh purchase benchmark result is missing")
    value = json.loads(exported)
    metadata = run.reports / "metadata"
    metadata.mkdir(parents=True, exist_ok=True)
    (metadata / "purchase-latency.json").write_text(json.dumps(value, indent=2) + "\n", encoding="utf-8")
    return validate_metrics(value, run_id)


if __name__ == "__main__":
    import sys
    from pathlib import Path
    if len(sys.argv) != 3:
        raise SystemExit("usage: purchase_benchmark.py RESULT.json RUN_ID")
    result = validate_metrics(json.loads(Path(sys.argv[1]).read_text(encoding="utf-8")), sys.argv[2])
    print(f"purchase p95 {result['p95_ms']:.1f} ms (limit {LIMIT_MS} ms): PASS")
