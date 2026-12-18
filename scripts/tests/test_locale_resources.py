import importlib.util
from pathlib import Path
import tempfile
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("locale_resources", ROOT / "scripts/generate_locale_strings.py")
locales = importlib.util.module_from_spec(spec)
spec.loader.exec_module(locales)


class LocaleResourceTest(unittest.TestCase):
    def setUp(self):
        parent = ROOT / "app/build/ui-guidelines/tool-tests"
        parent.mkdir(parents=True, exist_ok=True)
        self.temp = tempfile.TemporaryDirectory(dir=parent)
        self.resources = Path(self.temp.name)
        (self.resources / "xml").mkdir()
        (self.resources / "xml/locales_config.xml").write_text(
            '<locale-config xmlns:android="http://schemas.android.com/apk/res/android">'
            '<locale android:name="en"/><locale android:name="de"/></locale-config>', encoding="utf-8")
        self.default = '<resources xmlns:tools="http://schemas.android.com/tools">' + ''.join(
            f'<string name="key{i}" tools:ignore="MissingTranslation">Value {i}</string>' for i in range(80)) + (
            '<string name="format">%1$s: %2$d</string><string name="styled"><b>Bold</b></string></resources>')
        self.german = '<resources><!-- handwritten --><string name="key0" formatted="false">Handwritten</string>' + (
            '<string name="format">%2$d: %1$s</string><string name="styled"><b>Fett</b></string></resources>')
        for folder, text in [("values", self.default), ("values-de", self.german)]:
            (self.resources / folder).mkdir()
            (self.resources / folder / "strings.xml").write_text(text, encoding="utf-8")

    def tearDown(self):
        self.temp.cleanup()

    def test_check_preserves_all_keys_beyond_the_old_generator_and_writes_nothing(self):
        paths, texts = locales.prepare(self.resources)
        self.assertEqual(82, len(locales.entries(texts["en"])))
        self.assertEqual(self.default, paths["en"].read_text(encoding="utf-8"))
        self.assertEqual(self.german, paths["de"].read_text(encoding="utf-8"))

    def test_patch_preserves_handwritten_attributes_comments_styling_and_other_values(self):
        _, texts = locales.prepare(self.resources, {"de": {"key1": "New & value"}})
        self.assertIn('<!-- handwritten -->', texts["de"])
        self.assertIn('<string name="key0" formatted="false">Handwritten</string>', texts["de"])
        self.assertIn('<b>Fett</b>', texts["de"])
        self.assertEqual("New & value", locales.entries(texts["de"])["key1"].text)
        self.assertEqual(self.default, texts["en"])

    def test_update_escapes_android_literals_and_keeps_existing_attributes(self):
        _, texts = locales.prepare(self.resources, {"de": {"key0": "'Quote' & \"text\"\nnext"}})
        self.assertIn('formatted="false"', texts["de"])
        value = locales.entries(texts["de"])["key0"].text
        self.assertIn("\\'Quote\\'", value)
        self.assertIn("\\nnext", value)

    def test_reordered_indexed_placeholders_are_valid_but_changed_types_are_rejected(self):
        locales.prepare(self.resources, {"de": {"format": "%2$d -- %1$s"}})
        with self.assertRaisesRegex(ValueError, "placeholder mismatch"):
            locales.prepare(self.resources, {"de": {"format": "%2$s -- %1$s"}})

    def test_invalid_later_language_does_not_write_an_earlier_valid_patch(self):
        with self.assertRaises(ValueError):
            locales.prepare(self.resources, {"de": {"key0": "Valid"}, "en": {"missing": "Invalid"}})
        self.assertEqual(self.german, (self.resources / "values-de/strings.xml").read_text(encoding="utf-8"))

    def test_duplicate_keys_and_styled_replacement_are_rejected(self):
        with self.assertRaisesRegex(ValueError, "duplicate"):
            locales.entries('<resources><string name="a">One</string><string name="a">Two</string></resources>')
        with self.assertRaisesRegex(ValueError, "styled"):
            locales.prepare(self.resources, {"de": {"styled": "Flattened"}})

    def test_plain_percent_text_is_not_a_format_argument(self):
        self.assertEqual([], locales.signature("Reaching 100% is optional"))


if __name__ == "__main__":
    unittest.main()
