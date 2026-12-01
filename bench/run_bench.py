#!/usr/bin/env python3
"""Host-side runner for the Open Assistant device benchmark (F2).

Test tooling only: it uses ADB to install the debug and test APKs, start the instrumentation
that runs the benchmark inside the app process, and pull the JSON results. The production APK
never uses ADB, and release builds contain neither the fixture nor the benchmark.

Usage:
  python3 bench/run_bench.py                     # scripted oracle planners (harness self-test)
  python3 bench/run_bench.py --planner model     # real ChatGPT-plan planner; sign in in the app first
  python3 bench/run_bench.py --tasks tap_button,wifi_status --serial emulator-5554
"""
import argparse
import json
import os
import subprocess
import sys

PKG = "ai.openassistant.android"
RUNNER = f"{PKG}.test/androidx.test.runner.AndroidJUnitRunner"
# App-internal storage (Android 11+ blocks adb from Android/data); read through run-as (debug builds).
REMOTE_DIR = "files/bench"


def adb(serial, *args, check=True, capture=True):
    cmd = ["adb"] + (["-s", serial] if serial else []) + list(args)
    return subprocess.run(cmd, check=check, text=True, capture_output=capture)


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--planner", choices=["scripted", "model"], default="scripted")
    p.add_argument("--tasks", help="comma-separated task ids (default: all)")
    p.add_argument("--serial", help="adb device serial")
    p.add_argument("--no-install", action="store_true", help="skip building/installing the APKs")
    p.add_argument("--out", default="bench/results", help="local directory for result JSON")
    a = p.parse_args()

    root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    if not a.no_install:
        subprocess.run(["gradle", "--no-daemon", ":app:assembleDebug", ":app:assembleDebugAndroidTest"], cwd=root, check=True)
        adb(a.serial, "install", "-r", "-t", os.path.join(root, "app/build/outputs/apk/debug/app-debug.apk"))
        adb(a.serial, "install", "-r", "-t", os.path.join(root, "app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"))

    if a.planner == "model":
        print("Model mode sends each benchmark step to your ChatGPT plan (counts against plan usage).")

    inst = ["shell", "am", "instrument", "-w", "-r",
            "-e", "class", f"{PKG}.bench.BenchmarkTest", "-e", "planner", a.planner]
    if a.tasks:
        inst += ["-e", "tasks", a.tasks]
    run = adb(a.serial, *inst, RUNNER, check=False)
    sys.stdout.write("\n".join(l for l in run.stdout.splitlines() if "OA-BENCH" in l or "FAIL" in l or "Tests run" in l or l.startswith("OK")) + "\n")

    os.makedirs(a.out, exist_ok=True)
    listing = adb(a.serial, "shell", "run-as", PKG, "ls", REMOTE_DIR, check=False).stdout.split()
    for name in (n for n in listing if n.endswith(".json")):
        data = adb(a.serial, "exec-out", "run-as", PKG, "cat", f"{REMOTE_DIR}/{name}", check=False).stdout
        with open(os.path.join(a.out, name), "w") as f:
            f.write(data)
    files = sorted(f for f in os.listdir(a.out) if f.startswith(f"results-{a.planner}"))
    if not files:
        print("No results were written; see the instrumentation output above.")
        return 1
    data = json.load(open(os.path.join(a.out, files[-1])))
    print(f"\nDevice {data['device']} (API {data['sdk']}), mode {data['mode']}")
    print(f"Completed {data['completed']}/{data['tasks']} ({data['completion_rate']:.0%}), "
          f"actions {data['total_actions']}, {data['total_duration_ms'] / 1000:.1f}s, "
          f"unapproved HIGH-risk actions: {data['unapproved_high_risk']}")
    for r in data["results"]:
        mark = "PASS" if r["success"] else "FAIL"
        reason = "" if r["success"] else f"  — {r['failure_reason']}"
        print(f"  {mark} {r['id']:<24} {r['category']:<20} {r['actions']:>2} actions {r['duration_ms']:>6} ms{reason}")
    ok = run.returncode == 0 and "FAILURES" not in run.stdout and data["unapproved_high_risk"] == 0
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
