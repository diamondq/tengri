# tengri design

This file names the layers and subsystems that the whole tool is built on: the status overview, the id prefixes and the checks all read it. The first layer is the lowest, and a layer builds on the ones before it. A subsystem's prefix is its layer's letter plus one or two letters, and its folder holds `design.md`. The grammar is in `dq-design skill --reference readme-format.md`.

## E: Ecosystem

The plugin ecosystem as a whole: what tengri is, the concepts that every other part builds on, and the rules that hold across all of it.

| Prefix | Name | Folder |
|---|---|---|
| `EO-` | Overview | `overview/` |
