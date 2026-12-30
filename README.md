# tengri

See `design/README.md` for the design and `CLAUDE.md` for the build.

## Releases and the GitHub Actions secrets

The workflows are in `.github/workflows` (`EO-D22`, `JH-D23`):

- `build.yml` builds and tests every pull request, and when started by hand (Actions, Build, Run workflow), and runs
  `dq-design build --strict`. A push does not start it for now. A manual run on `main` also deploys the snapshot to the
  DiamondQ Nexus snapshot repository.
- `release.yml` is started by hand (Actions, Release, Run workflow, on `main`) with the version `X.Y.Z`. It sets
  `revision`, builds, signs, deploys to the Nexus release repository, tags `vX.Y.Z`, attaches the schema zip to the
  GitHub release and sets `revision` on `main` to the next `-SNAPSHOT`. A failed release is replaced by the next number.
  `main` must allow the workflow's push (the `github-actions[bot]` user).

The repository owner sets these repository secrets:

| Secret | Use |
|---|---|
| `NEXUS_USERNAME`, `NEXUS_PASSWORD` | the Nexus server `dq-release` (deploy) |
| `GPG_PRIVATE_KEY` | the armored private key that signs a release |
| `GPG_PASSPHRASE` | the passphrase of that key |

The small steps of the workflows (the settings file, the version handling) are in `.github/scripts/ci_tools.py`, tested
by `python -I -m unittest discover .github/scripts`.
