# P-C1 Component ecosystem: concepts and direction

Summary: P-C1 Status: open Scope: project Desc: Record what tengri is: an open-source component ecosystem that lets host languages use components written in any language, embedded, local or remote.

- *Created:* 2026-12-27
- *Spawned:*
- *Outcome:*

## Purpose

tengri is an open-source component ecosystem. At the highest level, it lets a "host" program, written in a language such
as C, Java or Python, use functionality provided by "components", which are written in the same language as the host or
in a different one.

## Concepts

- **Host.** A program in some language that uses components.
- **Component.** A unit of functionality that a host uses. It may be written in the same language as the host or in a
  different one.
- **Placement.** Where a component runs relative to its host. There are three placements:
  1. Embedded: the component is loaded directly into the host.
  2. Local: the component runs in a separate executable on the same computer.
  3. Distributed: the component runs on a completely different computer.

## Direction

- A host should use a component the same way whatever the component's language and whatever its placement.
- The ecosystem is open source (Apache 2.0, see `LICENSE`).

## Questions to settle when accepted

- Which host and component languages does the first version support?
- How does a host describe and discover a component and its functionality (a contract description, a registry, or
  something else)?
- Is the component's placement hidden from the host, or can the host see and choose it?
- What carries calls between a host and a component that is not embedded (a wire protocol and transport)?
- Which further subsystems does the design need beyond `EO-` Overview in `design/README.md`?
- Which languages count as "major" for EO-D1?
