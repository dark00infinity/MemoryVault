# Firebase Test Lab run

Question: does the phone freezing during indexing, and do the GPU digit errors, also happen on current firmware and on phones other than a Galaxy S24?

What runs (`TestLabRun`): downloads both models from the app's pinned addresses, indexes 300 pictures drawn from the test corpus, then answers the 88 long-document questions on the GPU. Nothing personal goes to the rented phones: no `files/real`, no vault.

## One-time setup (owner)

1. Install the Google Cloud CLI: `winget install Google.CloudSDK`, then open a new terminal.
2. `gcloud auth login`
3. Create a project at console.firebase.google.com, or use an existing one. Note its project id.
4. Plan: Spark (free) allows 5 physical-device runs a day. Blaze gives 30 free minutes a day, then $5 per device-hour, billed per minute. Budget alerts do not cap charges. A run here is two phones for up to 45 minutes, so at most about $7.50 on Blaze.

## Run

    scripts/testlab.sh list

Choose one current Samsung and one non-Samsung phone, each with a recent API level. An Exynos Samsung is the closest match to the phone that froze, if one is on offer; the S24 sold in some countries uses a Snapdragon chip. `run.txt` records the chip of each phone (`Build.SOC_MODEL`).

    SAMSUNG=<model>,<api> OTHER=<model>,<api> scripts/testlab.sh run <project-id>

## Reading the results

- `run.txt` in the pulled folder: the phone, its firmware, its chip, the time and result of each part.
- A phone that freezes ends the run with no pulled files: the matrix shows an inconclusive or failed result and the device log stops. That counts as a freeze only if the log shows no test failure before it.
- Digit errors: `python research/longdoc_report.py` on the pulled `outcomes_longdoc.jsonl`, compared with the S24's GPU run (12 garbled).
