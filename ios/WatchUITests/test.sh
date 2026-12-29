#!/bin/bash
# Runs one UI test on the booted watch simulator $WATCH: test.sh testSession
set -o pipefail
xcodebuild test-without-building -xctestrun "$(ls "$(dirname "$0")"/../build-watch/Build/Products/*.xctestrun)" \
  -destination "id=$WATCH" -parallel-testing-enabled NO -only-testing:"RunPlanWatchUITests/RunPlanWatchUITests/$1" 2>&1 | grep -vE '^\s+t = ' | tail -200
