#!/usr/bin/env python
"""The rename script of P-C27 (EO-D32, JH-I57).

It reads scripts/rename-mapping.toml, which holds the old and new names, and renames the words of the design, the manual,
the README and CLAUDE.md (and, with --groups all, the schema YAML). Without --write it changes nothing: it prints a
dry run, and --diff FILE writes the whole change as a unified diff.

    python scripts/rename_vocabulary.py                       the dry run, with a summary
    python scripts/rename_vocabulary.py --diff out.diff       also write the diff
    python scripts/rename_vocabulary.py --write               apply it (the user commits it with the approval bypass)

The agent never runs --write on this repository and never sets the approval bypass (JH-I57).
"""

import argparse
import difflib
import fnmatch
import os
import re
import subprocess
import sys
import tomllib
from collections import Counter, defaultdict
from dataclasses import dataclass, field
from pathlib import Path

HERE = Path(__file__).resolve().parent
GROUPS = {
    "design": ["design/**/*.md"],
    "manual": ["manual/**/*.md"],
    "readme": ["README.md", "CLAUDE.md"],
    "schema": ["tengri-schemas/src/main/resources/schemas/*.yaml"],
    # JH-I58: the schema module and the schema generator, with its tests and fixtures
    "schemas-module": ["tengri-schemas/**/*.java", "tengri-schemas/**/*.yaml"],
    # JH-I59: every Java source and YAML of the Java tree, with the tests and the examples
    "code": ["java/**/*.java", "java/**/*.yaml", "java/**/*.yml"],
    "generator": ["java/tengri-java-schema-generator/**/*.java", "java/tengri-java-schema-generator/**/*.yaml",
                  "java/tengri-java-schema-generator/**/*.yml", "java/tengri-java-schema-generator/**/*.txt",
                  "java/tengri-java-schema-generator/**/*.md"],
}
DEFAULT_GROUPS = ["design", "manual", "readme"]
WORD = r"[A-Za-z0-9_]"
RECORD_START = re.compile(r"^- \*\*([A-Z]+-[DQR]\d+)\*\*", re.M)
ITEM_START = re.compile(r"^### ([A-Z]+-I\d+)\b", re.M)
SECTION_START = re.compile(r"^#{1,3} ", re.M)
TITLE = re.compile(r"^- \*\*([A-Z]+-[DQR]\d+)\*\* \*\([^)]*\)\* \*\*(.+?)\*\*", re.M)


@dataclass
class Rule:
    index: int
    status: str
    kind: str
    old: str
    new: str
    except_before: list = field(default_factory=list)
    except_after: list = field(default_factory=list)
    except_char_before: list = field(default_factory=list)
    except_decl: bool = False
    only_paths: list = field(default_factory=list)
    skip_paths: list = field(default_factory=list)
    patterns: list = field(default_factory=list)

    def label(self) -> str:
        return f"{self.old} -> {self.new}"


@dataclass
class Match:
    start: int
    end: int
    rule: Rule
    text: str


def load_mapping(path: Path):
    data = tomllib.loads(path.read_text(encoding="utf-8"))
    rules = []
    for i, row in enumerate(data["rule"]):
        rule = Rule(i, row["status"], row["kind"], row["old"], row["new"],
                    [w.lower() for w in row.get("except_before", [])], [w.lower() for w in row.get("except_after", [])],
                    row.get("except_char_before", []), row.get("except_decl", False), row.get("only_paths", []), row.get("skip_paths", []))
        rule.patterns = compile_rule(rule)
        rules.append(rule)
    return rules, data


def compile_rule(rule: Rule):
    if rule.kind == "text":
        return [re.compile(re.escape(rule.old))]
    if rule.kind == "regex":
        return [re.compile(rule.old)]
    if rule.kind in ("word", "word1"):
        tokens = rule.old.split()
        gap = r"(?:[ \t]+|[ \t]*\n[ \t]*)"
        patterns = []
        for first in (tokens[0], tokens[0][0].upper() + tokens[0][1:]):
            parts = [re.escape(first)] + [re.escape(t) for t in tokens[1:]]
            plural = "(s)?" if rule.kind == "word" else ""
            patterns.append(re.compile(f"(?<!{WORD})" + gap.join(parts) + plural + f"(?!{WORD})"))
        return patterns
    raise ValueError(f"unknown kind {rule.kind!r} in the rule {rule.label()}")


def replacement(rule: Rule, m: re.Match) -> str:
    if rule.kind == "regex":
        result = m.expand(rule.new)
        # an article inside the match ("returns a plugin") follows the first letter of the new word
        inner = re.search(r"(?<![A-Za-z])([Aa]n?)([ \t]+)(\S+)$", result)
        if inner:
            article = ("An" if inner.group(1)[0] == "A" else "an") if vowel(inner.group(3)) else (
                "A" if inner.group(1)[0] == "A" else "a")
            result = result[:inner.start()] + article + inner.group(2) + inner.group(3)
        return result
    if rule.kind == "text":
        return rule.new
    new = rule.new
    if rule.kind == "word":
        if m.lastindex and m.group(m.lastindex) == "s":
            new += "s"
    if m.group(0)[0].isupper():
        new = new[0].upper() + new[1:]
    return new


DECL_PREFIX = re.compile(r"^[ \t]*(?:@\w+(?:\([^)]*\))?[ \t]+)*(?:(?:public|private|protected|static|abstract|sealed|non-sealed|final)[ \t]+)*$")
DECL_NAME = re.compile(r"^[ \t]+[A-Za-z]")
BEFORE = re.compile(r"([A-Za-z0-9_`'-]+)[ \t]*\n?[ \t]*$")
AFTER = re.compile(r"^[ \t]*\n?[ \t]*([A-Za-z0-9_`'-]+)")


def excepted(rule: Rule, text: str, m: re.Match) -> bool:
    """A match that a rule leaves alone because of the word before it or after it (for example 'Java interface')."""
    if rule.except_char_before and m.start() > 0 and text[m.start() - 1] in rule.except_char_before:
        return True
    if rule.except_decl:
        # a Java declaration: the word starts a line (after the modifiers) and a name follows, as in "interface Builder {"
        line_start = text.rfind("\n", 0, m.start()) + 1
        if DECL_PREFIX.match(text[line_start:m.start()]) and DECL_NAME.match(text[m.end():m.end() + 3]):
            return True
    if rule.except_before:
        b = BEFORE.search(text[max(0, m.start() - 40):m.start()])
        if b and b.group(1).lower().strip("`'") in rule.except_before:
            return True
    if rule.except_after:
        a = AFTER.match(text[m.end():m.end() + 40])
        if a and a.group(1).lower().strip("`'") in rule.except_after:
            return True
    return False


def find_matches(text: str, rules, statuses) -> list:
    found = []
    for rule in rules:
        if rule.status not in statuses:
            continue
        for pattern in rule.patterns:
            for m in pattern.finditer(text):
                if excepted(rule, text, m):
                    continue
                found.append(Match(m.start(), m.end(), rule, replacement(rule, m)))
    found.sort(key=lambda x: (x.start, -(x.end - x.start), x.rule.index))
    chosen, last_end = [], -1
    for match in found:
        if match.start >= last_end:
            chosen.append(match)
            last_end = match.end
    return chosen


def protected_ranges(text: str, keep_records) -> list:
    """The character ranges of the records that the script never changes."""
    ranges = []
    for m in RECORD_START.finditer(text):
        if m.group(1) in keep_records:
            nxt = RECORD_START.search(text, m.end())
            sec = SECTION_START.search(text, m.end())
            ends = [x.start() for x in (nxt, sec) if x]
            ranges.append((m.start(), min(ends) if ends else len(text)))
    for m in ITEM_START.finditer(text):
        if m.group(1) in keep_records:
            sec = SECTION_START.search(text, m.end())
            ranges.append((m.start(), sec.start() if sec else len(text)))
    return ranges


ARTICLE = re.compile(r"(?<![A-Za-z])([Aa]n?)([ \t]+[`*_\"(]*)$")


def vowel(text: str) -> bool:
    for c in text:
        if c.isalpha():
            return c.lower() in "aeiou"
    return False


def apply(text: str, matches: list, protected: list) -> str:
    out, pos = [], 0
    for match in matches:
        if any(a <= match.start < b for a, b in protected):
            continue
        out.append(text[pos:match.start])
        # "a" or "an" in front of the word changes with the first letter of the replacement
        tail = "".join(out)[-24:]
        old_text = text[match.start:match.end]
        if vowel(old_text) != vowel(match.text):
            m = ARTICLE.search(tail)
            if m:
                joined = "".join(out)
                fixed = ("An" if m.group(1)[0] == "A" else "an") if vowel(match.text) else (
                    "A" if m.group(1)[0] == "A" else "a")
                cut = len(joined) - len(m.group(0))
                out = [joined[:cut] + fixed + m.group(2)]
        out.append(match.text)
        pos = match.end
    out.append(text[pos:])
    return "".join(out)


def collect_files(root: Path, groups, skip_files, keep_files) -> list:
    files = []
    for group in groups:
        for pattern in GROUPS[group]:
            for path in sorted(root.glob(pattern)):
                rel = path.relative_to(root).as_posix()
                if not path.is_file() or rel in skip_files or "/.venv/" in rel or "/target/" in rel:
                    continue
                if any(fnmatch.fnmatch(path.name, k) for k in keep_files):
                    continue
                if path not in files:
                    files.append(path)
    return files


def applies(rule: Rule, rel: str) -> bool:
    """Whether a rule is for the file: only_paths and skip_paths are prefixes of the path from the root."""
    if rule.only_paths and not rel.startswith(tuple(rule.only_paths)):
        return False
    return not (rule.skip_paths and rel.startswith(tuple(rule.skip_paths)))


def renamed_path(path: Path, rules) -> Path:
    """The new name of a file whose name holds an old word (the hyphens of a file name stand for spaces)."""
    texts = [r for r in rules if r.status in ("agreed", "derived") and r.kind == "text"]
    name = apply(path.name, find_matches(path.name, texts, ("agreed", "derived")), [])
    suffix = Path(name).suffix
    stem = name[:len(name) - len(suffix)] if suffix else name
    spaced = stem.replace("-", " ")
    words = [r for r in rules if r.status in ("agreed", "derived") and r.kind in ("word", "word1")]
    new = apply(spaced, find_matches(spaced, words, ("agreed", "derived")), []).replace(" ", "-")
    return path.with_name(new + suffix) if new + suffix != path.name else path


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--root", default=str(HERE.parent), help="the tree to change (default: this repository)")
    parser.add_argument("--mapping", default=str(HERE / "rename-mapping.toml"))
    parser.add_argument("--groups", default=",".join(DEFAULT_GROUPS),
                        help="design, manual, readme, schema, schemas-module, generator, code, or all (default: design,manual,readme)")
    parser.add_argument("--diff", help="write the unified diff of the whole change to this file")
    parser.add_argument("--write", action="store_true", help="apply the change (the dry run is the default)")
    parser.add_argument("--only", action="append", default=[],
                        help="only the files whose path holds this text (repeat for several)")
    parser.add_argument("--no-rename", action="store_true", help="change the text of the files, and do not rename them")
    args = parser.parse_args(argv)

    root = Path(args.root).resolve()
    rules, data = load_mapping(Path(args.mapping))
    groups = list(GROUPS) if args.groups == "all" else args.groups.split(",")
    keep_records = set(data.get("keep_records", []))
    files = collect_files(root, groups, set(data.get("skip_files", [])), data.get("keep_files", []))
    if args.only:
        files = [f for f in files if any(o in f.relative_to(root).as_posix() for o in args.only)]

    counts = Counter()
    per_rule_files = defaultdict(set)
    changed, diffs, remaining = {}, [], Counter()
    remaining_files = defaultdict(set)
    review = {r["name"]: (re.compile(r["pattern"]), Counter()) for r in data.get("review", [])}
    for path in files:
        text = path.read_text(encoding="utf-8")
        rel = path.relative_to(root).as_posix()
        protected = protected_ranges(text, keep_records)
        file_rules = [r for r in rules if applies(r, rel)]
        for match in find_matches(text, file_rules, ("agreed", "derived", "open")):
            if any(a <= match.start < b for a, b in protected):
                continue
            counts[match.rule.index] += 1
            per_rule_files[match.rule.index].add(rel)
        new = apply(text, find_matches(text, file_rules, ("agreed", "derived")), protected)
        if new != text:
            changed[path] = new
            diffs.extend(difflib.unified_diff(text.splitlines(True), new.splitlines(True), "a/" + rel, "b/" + rel))
        for m in re.finditer(r"[A-Za-z0-9_.<>-]*[Pp]lugin[A-Za-z0-9_<>-]*", new):
            if not any(a <= m.start() < b for a, b in protected_ranges(new, keep_records)):
                remaining[m.group(0)] += 1
                remaining_files[m.group(0)].add(rel)
        for name, (pattern, counter) in review.items():
            for m in pattern.finditer(new):
                lo = new.rfind("\n", 0, m.start()) + 1
                before = new[lo:m.start()].split()[-1:] or [""]
                after = new[m.end():new.find("\n", m.end())].split()[:1] or [""]
                counter[f"{before[0]} {m.group(0)} {after[0]}"] += 1

    print(f"Root: {root}")
    print(f"Files read: {len(files)} ({', '.join(groups)}); files that change: {len(changed)}")
    for status in ("agreed", "derived", "open"):
        print(f"\nRules, {status} ({'applied' if status != 'open' else 'counted, never applied'}):")
        for rule in rules:
            if rule.status == status and counts[rule.index]:
                print(f"  {counts[rule.index]:5d} in {len(per_rule_files[rule.index]):3d} files  {rule.label()}")
        unused = [r.label() for r in rules if r.status == status and not counts[r.index]]
        if unused:
            print(f"        no match: {'; '.join(unused)}")
    print("\nWords with 'plugin' that no rule changes (decide each, then add a row):")
    for word, n in remaining.most_common():
        print(f"  {n:5d}  {word}  ({len(remaining_files[word])} files)")
    if not remaining:
        print("  none")
    print("\nWords that stay, to check by hand (the most common contexts):")
    for name, (_, counter) in review.items():
        print(f"  {name}: {sum(counter.values())} places")
        for context, n in counter.most_common(8):
            print(f"      {n:4d}  {context}")
    long_titles = []
    for path, new in changed.items():
        for m in TITLE.finditer(new):
            if len(m.group(2)) > 80 and not any(a <= m.start() < b for a, b in protected_ranges(new, keep_records)):
                long_titles.append(f"{m.group(1)} ({len(m.group(2))} characters): {m.group(2)}")
    print("\nTitles of records that become longer than 80 characters (shorten them by hand, with the bypass):")
    for line in long_titles:
        print(f"  {line}")
    if not long_titles:
        print("  none")
    renames = []
    for path in ([] if args.no_rename else files):
        rel = path.relative_to(root).as_posix()
        new_path = renamed_path(path, [r for r in rules if applies(r, rel)])
        if new_path != path:
            renames.append((path, new_path))
    print("\nFiles that are renamed:")
    for old, new in renames:
        print(f"  {old.relative_to(root).as_posix()} -> {new.name}")
    if not renames:
        print("  none")

    if args.diff:
        Path(args.diff).write_text("".join(diffs), encoding="utf-8", newline="")
        print(f"\nDiff written to {args.diff} ({len(diffs)} lines)")
    if not args.write:
        print("\nDry run: nothing was changed. Use --write to apply it.")
        return 0
    for path, new in changed.items():
        path.write_text(new, encoding="utf-8", newline="")
    for old, new in renames:
        if (root / ".git").exists():
            subprocess.run(["git", "mv", str(old), str(new)], cwd=root, check=True)
        else:
            os.rename(old, new)
    print(f"\nWritten: {len(changed)} files changed, {len(renames)} renamed.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
