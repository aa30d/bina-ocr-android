#!/usr/bin/env bash
# Turn the tail of a Gradle log into one line-safe error annotation, so a failed
# run is readable from the checks API and the PR UI without downloading artifacts.
set -euo pipefail
log="${1:-gradle.log}"
if [ ! -f "$log" ]; then
  echo "::error::Gradle failed but wrote no log"
  exit 0
fi
python3 - "$log" <<'PY'
import sys

with open(sys.argv[1], encoding="utf-8", errors="replace") as handle:
    lines = handle.read().splitlines()

markers = ("e: ", "w: ", "FAILURE:", "* What went wrong", "Caused by:", "Execution failed", "> Task")
interesting = [line for line in lines if line.startswith(markers) or " error: " in line]
body = interesting[-120:] + ["--- tail of the log ---"] + lines[-200:]
message = "\n".join(body).replace("%", "%25").replace("\r", "").replace("\n", "%0A")
print("::error title=Gradle build failed::" + message[:60000])
PY
