# Contributing

1. Check [`.gsd/ROADMAP.md`](.gsd/ROADMAP.md) and [`.gsd/STATE.md`](.gsd/STATE.md) for open phase tasks.
2. Read [`AGENTS.md`](AGENTS.md) for module and manifest boundaries.
3. Run tests and flavor builds before opening a PR:
   ```bash
   gradle --no-daemon --max-workers=4 :core-parser:test :app:assembleIrDirectDebug :app:assembleGlobalStoreDebug
   ```
4. Never commit secrets, keystores, or real ad IDs. Keep `:core-parser` free of Android dependencies.
