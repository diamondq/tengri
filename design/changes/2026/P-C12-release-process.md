# P-C12 The release process

Summary: P-C12 Status: done Scope: E Desc: Release tengri with one lockstep version, from GitHub Actions to the DiamondQ Nexus repository, with the schema consumed outside Java as a zip artifact of `tengri-interfaces`.

- *Created:* 2026-12-28
- *Outcome:* The build has one `${revision}` (`1.0.0-SNAPSHOT`), the Nexus `distributionManagement` and the schema zip of `tengri-interfaces` (JH-I29; EO-D22, JH-D23), and `.github/workflows/build.yml` and `release.yml` with their scripts and tests (JH-I30). The workflows were only parsed and their scripts tested: no release has run on GitHub yet, so the four secrets and the first test release are still to be done by the repository owner.
- *Spawned:* `EO-D22`, `JH-D23`, `JH-I29`, `JH-I30`

Source: the user's discussion of 2026-12-28 about the release cycle. The user's answers: the DiamondQ Nexus repository,
a lockstep version, releases driven by CI, the schema and `tengri-interfaces` consumed outside Java through a Nexus
artifact (not per-language registries), GitHub Actions (the Jenkins flag of `master-parent` is an anachronism), the
repository is public on GitHub, and the first published version is `1.0.0`.

## Why

The repository has no CI and no release steps. `master-parent` 7.0.59 already holds the Nexus release and snapshot
repositories, a flatten step for CI-friendly versions and a signing profile, but the signing profile activates only on
the property `jenkins=true`, which a GitHub Actions job has to set.

## Questions to settle when accepted

1. *(done; by JH-D23)* Does a leaf project inherit the `distributionManagement` of `master-parent`, or does tengri declare it? No: tengri declares it in the root POM.
2. *(done; by JH-D23)* Which secrets does the workflow need (Nexus credentials, the GPG key and its passphrase), and who holds them? Four repository secrets, set by the repository owner.
3. *(done; by JH-D23)* Does a release run from a manual dispatch or from a pushed tag? A manual dispatch.
