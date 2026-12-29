"""Tests of scripts/rename_vocabulary.py (EO-D32, JH-I57). Run: python scripts/test_rename_vocabulary.py"""

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import rename_vocabulary as rv  # noqa: E402

ALL_RULES, DATA = rv.load_mapping(Path(__file__).resolve().parent / "rename-mapping.toml")
# the rules of the design and the manual; the ones for the Java tree only (only_paths) are tested apart
RULES = [r for r in ALL_RULES if not r.only_paths]


def run(text: str, statuses=("agreed", "derived"), keep=()) -> str:
    protected = rv.protected_ranges(text, set(keep))
    return rv.apply(text, rv.find_matches(text, RULES, statuses), protected)


class RenameTest(unittest.TestCase):
    def test_eo_d32_plural_and_capital(self):
        self.assertEqual("A component and two components. Components.", run("A plugin and two plugins. Plugins."))

    def test_eo_d32_longest_phrase_wins(self):
        self.assertEqual("the shim contract and a contract and the instance",
                         run("the plugin shim interface and a plugin interface and the plugin object"))

    def test_eo_d32_article_follows_the_first_letter(self):
        self.assertEqual("an instance, a contract, an `InstanceRef`, a `ComponentRef`",
                         run("a plugin object, a plugin interface, a `PluginInstance`, a `PluginRef`"))

    def test_eo_d32_phrase_wrapped_over_two_lines(self):
        self.assertEqual("the shim contract of the shim", run("the plugin\n  shim interface of the plugin shim"))

    def test_eo_d32_names_are_exact_text(self):
        self.assertEqual("InstanceRef ComponentRef Shim JavaShim ComponentFinder InstanceEntry @Contract",
                         run("PluginInstance PluginRef PluginShim JavaPluginShim TengriProvider TengriInstance "
                             "@TengriInterface"))

    def test_eo_d32_a_name_with_a_longer_rule_wins(self):
        self.assertEqual("InstanceNotFound ShimConfigDescription EmbeddedShim EmbeddedComponentRegistry",
                         run("PluginInstanceNotFound PluginShimConfigDescription EmbeddedPluginShim "
                             "EmbeddedPluginRegistry"))

    def test_eo_d32_a_returned_plugin_is_an_instance(self):
        self.assertEqual("a method that returns an instance, the returned instance, returns instances",
                         run("a method that returns a plugin, the returned plugin, returns plugins"))

    def test_eo_d32_an_open_rule_is_never_applied(self):
        rule = rv.Rule(len(RULES), "open", "text", "Foo", "Bar")
        rule.patterns = rv.compile_rule(rule)
        text = "Foo and a plugin"
        applied = rv.apply(text, rv.find_matches(text, RULES + [rule], ("agreed", "derived")), [])
        self.assertEqual("Foo and a component", applied)

    def test_eo_d32_an_unknown_name_is_left_and_not_changed(self):
        self.assertEqual("TengriPluginThing", run("TengriPluginThing"))

    def test_eo_d32_the_names_decided_after_the_first_dry_run(self):
        self.assertEqual("TengriComponentSource JarComponentSourceTest componentsFolder ConfigurableComponent "
                         "componentContract", run("TengriPluginSource JarPluginSourceTest pluginFolder "
                                                  "ConfigurablePlugin pluginInterface"))

    def test_eo_d32_a_kept_record_is_not_changed(self):
        text = "- **EO-D32** *(approved)* **A.**\n  once a plugin\n\n- **EO-D14** *(approved)* **B.**\n  a plugin\n"
        self.assertEqual("- **EO-D32** *(approved)* **A.**\n  once a plugin\n\n- **EO-D14** *(approved)* **B.**\n"
                         "  a component\n", run(text, keep=("EO-D32",)))

    def test_eo_d32_a_kept_item_is_not_changed(self):
        text = "### JH-I57 Title\n\nSummary: a plugin\n\n### JH-I1 Other\n\nSummary: a plugin\n"
        self.assertEqual("### JH-I57 Title\n\nSummary: a plugin\n\n### JH-I1 Other\n\nSummary: a component\n",
                         run(text, keep=("JH-I57",)))

    def test_eo_d32_the_exceptions_of_a_rule(self):
        statuses = ("agreed", "derived", "open")
        self.assertEqual("a contract, a Java interface, the generated interface, the interface keyword",
                         run("an interface, a Java interface, the generated interface, the interface keyword", statuses))

    def test_eo_d32_a_keyword_in_code_and_a_header_are_left(self):
        self.assertEqual("`interface ComponentFinder<T>` and Tengri-Component-<id>-Interface and a contract",
                         run("`interface TengriProvider<T>` and Tengri-Plugin-<id>-Interface and an interface"))

    def test_eo_d32_a_name_in_the_java_tree_with_the_old_word_follows_it(self):
        text = "SeedPlugin pluginEntries mPlugins PluginDef PluginShim"
        code = [r for r in ALL_RULES if not r.only_paths or "java/".startswith(tuple(r.only_paths))]
        self.assertEqual("SeedComponent componentEntries mComponents ComponentDef Shim",
                         rv.apply(text, rv.find_matches(text, code, ("agreed", "derived")), []))

    def test_eo_d32_a_declaration_keeps_the_java_keyword(self):
        text = "public interface Greeter {\n  interface Builder {\n  }\n}\n// an interface of the schema\ninterface: Store\n"
        self.assertEqual("public interface Greeter {\n  interface Builder {\n  }\n}\n// a contract of the schema\n"
                         "contract: Store\n", run(text))

    def test_eo_d32_file_names(self):
        self.assertEqual(Path("manual/embedded-components.md"), rv.renamed_path(Path("manual/embedded-plugins.md"), RULES))
        self.assertEqual(Path("P-C6-tengri-jar-shim-as-a-shim.md"),
                         rv.renamed_path(Path("P-C6-tengri-jar-shim-as-a-plugin-shim.md"), RULES))

    def test_eo_d32_every_row_compiles_and_has_a_status(self):
        for rule in RULES:
            self.assertIn(rule.status, ("agreed", "derived", "open"), rule.label())
            self.assertTrue(rule.patterns, rule.label())


if __name__ == "__main__":
    unittest.main()
