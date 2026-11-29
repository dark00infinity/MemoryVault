# Prompt for Claude Code

Paste this into Claude Code, started in the repository root.

---

You are implementing `docs/review-fixes/IMPLEMENTATION_PLAN.md` in this Android project (Kotlin, Compose, Room + SQLCipher, LiteRT-LM).

1. Read, in this order:
   - `docs/review-fixes/IMPLEMENTATION_PLAN.md` (the plan; follow its ground rules exactly);
   - `docs/review-fixes/CHANGES.md` and `docs/review-fixes/MemoryVault_review.md`;
   - `README.md` (measured quality numbers, and the ideas already tried and rejected);
   - `reports/On-device memory AI frontier.md`, only the sections a task points to.
2. Work task by task from P0.1, with one commit per task on branch `review-fixes`, never on `main`.
3. After every task, run `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest`. A task is done only when they pass.
4. Keep `docs/review-fixes/PROGRESS.md` up to date: status, test counts, and every 🔧 device step with the exact `adb` command I need to run.
5. At a ⛔ gate, stop and ask me for the device numbers. Meanwhile, continue only with tasks that do not depend on them.
6. Before using an API the plan marks "verify", check it in the pinned library: sources jar, `javap`, or the official docs. If it differs from the plan, follow the library and note the difference in `PROGRESS.md`.
7. Never change retrieval or answer behaviour by default without the flag and A/B described in the plan.

Start with P0.1 and show me the baseline test results before applying patch 01.
