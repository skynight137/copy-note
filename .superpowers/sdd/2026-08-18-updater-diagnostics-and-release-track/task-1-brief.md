## Task 1: Generate release descriptions from the actual version

**Files:**
- Modify: `.github/scripts/prepare-release.sh` in the inline manifest-generation Node script
- Modify: `.github/scripts/test-release-artifacts.sh` fixture and assertions
- Modify: `app-release.json` description to match its current `version`

**Interfaces:**
- Consumes: The `VERSION` argument already passed to `prepare-release.sh`
- Produces: A manifest whose `description` is derived from `version`, while preserving existing digest, size, URL, and signature fields

- [ ] **Step 1: Write the failing release-artifact assertions**

Extend the fixture test so it runs the preparation script for both:

```text
1.0.0
1.0.0-dev.2
```

Assert the resulting manifest descriptions are exactly:

```text
Copy Note 1.0.0 stable release.
Copy Note 1.0.0-dev.2 development release.
```

Update the fixture helper so the version argument is configurable instead of always using `1.0.0`.

- [ ] **Step 2: Run the release-artifact test and verify it fails**

Run:

```bash
bash .github/scripts/test-release-artifacts.sh
```

Expected: the new description assertions fail because the current script preserves the stale fixture description.

- [ ] **Step 3: Implement canonical description generation**

Inside `.github/scripts/prepare-release.sh`, set `manifest.description` in the existing Node script:

```javascript
const isDevelopment = version.includes("-");
manifest.description = `Copy Note ${version} ${
  isDevelopment ? "development" : "stable"
} release.`;
```

Do not use the previous manifest description as a fallback.

- [ ] **Step 4: Update the checked-in manifest**

Change `app-release.json` so its current `version` and `description` agree:

```json
"version": "1.0.4-dev.3",
"description": "Copy Note 1.0.4-dev.3 development release."
```

- [ ] **Step 5: Run the release-artifact test and verify it passes**

Run:

```bash
bash .github/scripts/test-release-artifacts.sh
```

Expected: all release artifact tests pass, including atomic failure behavior and both description cases.

- [ ] **Step 6: Commit the release metadata fix**

```bash
git add .github/scripts/prepare-release.sh .github/scripts/test-release-artifacts.sh app-release.json
git commit -m "fix(release): derive manifest descriptions from version"
```

---

