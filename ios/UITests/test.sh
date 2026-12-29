#!/bin/bash
# Runs one UI test on the booted simulator $DEVICE: test.sh testPages
set -o pipefail
xcodebuild test-without-building -xctestrun "$(ls "$(dirname "$0")"/../build/Build/Products/*.xctestrun)" \
  -destination "id=$DEVICE" -parallel-testing-enabled NO -only-testing:"RunPlanUITests/RunPlanUITests/$1" 2>&1 | grep -vE '^\s+t = ' | tail -250
