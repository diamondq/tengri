"""Tests of the workflow version handling and settings (EO-D22, JH-D23). Run: python -I -m unittest discover .github/scripts"""
import os
import sys
import unittest
import xml.etree.ElementTree as ET

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import ci_tools  # noqa: E402


class CiToolsTest(unittest.TestCase):
    def test_eo_d22_next_snapshot(self):
        self.assertEqual(ci_tools.next_snapshot("1.0.0"), "1.0.1-SNAPSHOT")
        self.assertEqual(ci_tools.next_snapshot("1.9.9"), "1.9.10-SNAPSHOT")

    def test_jh_d23_release_version_is_plain(self):
        for bad in ("1.0", "1.0.0-SNAPSHOT", "v1.0.0", "01.0.0", "1.0.0 ", ""):
            with self.assertRaises(ValueError):
                ci_tools.check_version(bad)
        self.assertEqual(ci_tools.check_version("2.10.3"), "2.10.3")

    def test_eo_d22_set_revision_changes_only_the_property(self):
        pom = "<project><properties><revision>1.0.0-SNAPSHOT</revision><x>1</x></properties></project>"
        self.assertEqual(ci_tools.set_revision(pom, "1.0.0"),
                         "<project><properties><revision>1.0.0</revision><x>1</x></properties></project>")
        with self.assertRaises(ValueError):
            ci_tools.set_revision("<project/>", "1.0.0")

    def test_eo_d22_real_pom_has_one_revision(self):
        root = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
        with open(os.path.join(root, "pom.xml"), encoding="utf-8") as f:
            text = f.read()
        self.assertEqual(ci_tools.set_revision(text, "9.9.9").count("<revision>9.9.9</revision>"), 1)

    def test_jh_d23_settings_xml_escapes_and_parses(self):
        ns = {"m": "http://maven.apache.org/SETTINGS/1.0.0"}
        root = ET.fromstring(ci_tools.settings_xml("u", "p&<w>"))
        self.assertEqual(root.find("m:servers/m:server/m:id", ns).text, "dq-release")
        self.assertEqual(root.find("m:servers/m:server/m:password", ns).text, "p&<w>")


if __name__ == "__main__":
    unittest.main()
