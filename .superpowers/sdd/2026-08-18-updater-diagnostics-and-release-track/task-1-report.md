Changed files:
- .github/scripts/prepare-release.sh
- .github/scripts/test-release-artifacts.sh
- app-release.json

Commands run and results:
- bash .github/scripts/test-release-artifacts.sh — failed first with: FAIL: prepare should fail when signing fails
- bash .github/scripts/test-release-artifacts.sh — passed after fixes: Release artifact tests passed
- git add .github/scripts/prepare-release.sh .github/scripts/test-release-artifacts.sh app-release.json && git commit -m "fix(release): derive manifest descriptions from version" — passed

Commit hash:
- 94259b69bac554f1dd1524d4b1964bc2a899c2ab

Concerns:
- The release-artifact test helper now accepts an optional version argument and preserves atomic-failure coverage; no other concerns noted.
