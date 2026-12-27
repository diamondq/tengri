# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## State of the repository

`tengri` is at its start: it holds only the Apache 2.0 `LICENSE`, `requirements.txt`, `.gitignore` and a local `.venv/`. There is no source code, build, lint or test setup yet, so add the commands here once they exist.

## Environment

- Python dependencies are in `requirements.txt` and are installed into `.venv/` (git-ignored). On this machine the executable is `python`, not `python3`.
- Create or refresh the environment from the repository root:
  - `python -m venv .venv`
  - `.venv\Scripts\python.exe -m pip install -r requirements.txt`
- The only requirement is `dq-design`, pinned to a release tag of its GitHub repository (`git+https://github.com/diamondq/dq-design.git@v0.3.13`), not to PyPI. To upgrade, change the tag in `requirements.txt` to the newest `v*` tag of that repository.
- `dq-design` installs a `dq-design` command into `.venv\Scripts`. It manages a project's design-docs tree (decisions, questions, research, implementation items) and is configured per project by a `dq-design.toml` file. This repository's is `dq-design.toml`, and its design docs are in `design/`.

<!-- dq-design:begin -->
## Design (dq-design)

This project keeps its design with dq-design. Use the `dq-design` skill for every design query and rule: run `dq-design skill` to load it, `dq-design ready --next --ai` for what to do next, and `dq-design build --strict` before every commit. `design/README.md` names the layers and subsystems.

Rules that belong to this project alone (which installation of dq-design to run, where a map of old ids is) go outside the markers of this section.
<!-- dq-design:end -->
