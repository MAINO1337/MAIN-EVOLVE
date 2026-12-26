#!/usr/bin/env bash
# Use the same source-of-truth validator as the fast CI preflight. This avoids
# package ownership drifting between Python, shell and the workflow matrix.
set -euo pipefail
python3 scripts/ci/ci_preflight.py
