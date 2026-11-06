#!/usr/bin/env bash
# Runs TestLabRun on rented phones in Firebase Test Lab: does the freezing, and do the GPU digit errors, also happen there?
#
#   scripts/testlab.sh list                         phones on offer (physical only)
#   SAMSUNG=<model>,<api> OTHER=<model>,<api> scripts/testlab.sh run <project-id>
#   scripts/testlab.sh fetch <results-dir>          copies the results to testlab_results/ (outside the repository)
#
# Needs the Google Cloud CLI, signed in, and a Firebase project (docs/test_lab.md). Only the corpus in the test code goes to
# the rented phones; files/real and the real vault are never part of a run.
set -eu
cd "$(git rev-parse --show-toplevel)"
LAB=com.memoryvault.app.lab

case "${1:-}" in
list)
  gcloud firebase test android models list --filter="form=PHYSICAL" --format="table(id, manufacturer, name, supportedVersionIds.list())"
  ;;
run)
  project=${2:?give the Firebase project id}
  samsung=${SAMSUNG:?set SAMSUNG=<model>,<api> from "scripts/testlab.sh list"}
  other=${OTHER:?set OTHER=<model>,<api> from "scripts/testlab.sh list"}
  ./gradlew :app:assembleLab :app:assembleLabAndroidTest -Plab -q
  dir="memoryvault-$(date +%Y%m%d-%H%M)"
  echo "results: $dir"
  gcloud firebase test android run --project "$project" --type instrumentation \
    --app app/build/outputs/apk/lab/app-lab.apk \
    --test app/build/outputs/apk/androidTest/lab/app-lab-androidTest.apk \
    --test-targets "class com.memoryvault.app.quality.TestLabRun" \
    --device "model=${samsung%,*},version=${samsung#*,}" \
    --device "model=${other%,*},version=${other#*,}" \
    --environment-variables "items=300,fresh=on,sharedEngine=on,answerModel=gemma-4-e2b-it-gpu-litertlm.litertlm,embedder=models/embeddinggemma-2-text-270m.litertlm" \
    --directories-to-pull "/sdcard/Android/data/$LAB/files/testlab" \
    --timeout 45m --num-flaky-test-attempts 0 --results-dir "$dir"
  ;;
fetch)
  dir=${2:?give the results folder printed by the run}
  bucket=${RESULTS_BUCKET:?set RESULTS_BUCKET to the gs:// bucket printed by the run}
  mkdir -p ../testlab_results
  gcloud storage cp -r "$bucket/$dir" ../testlab_results/
  ;;
*)
  sed -n 2,8p "$0"
  ;;
esac
