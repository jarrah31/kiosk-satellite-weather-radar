#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "$0")/.."
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
python3 -B -m unittest discover -s tests -v
javac -d "$work" src/local/radar/{Timeline,Viewport,PreviewServer,RequestBudget}.java tests/*Test.java
for suite in TimelineTest ViewportTest PreviewServerTest RequestBudgetTest; do
  java -cp "$work" "local.radar.$suite"
done
