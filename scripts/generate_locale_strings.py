# Modified from ABattery (https://github.com/abanana84/abattery); see NOTICE and LICENSE.
"""Validate canonical Android XML resources or apply an explicit translation patch."""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import re
import xml.etree.ElementTree as ET
from xml.sax.saxutils import escape, quoteattr

ROOT = Path(__file__).resolve().parents[1]
RESOURCES = ROOT / "app/src/main/res"
ANDROID = "{http://schemas.android.com/apk/res/android}"
FORMAT = re.compile(r"%(?:(\d+)\$)?[-#+0,(]*\d*(?:\.\d+)?([tT][a-zA-Z]|[bBhHsScCdoxXeEfgGaA%n])")
STRINGS = re.compile(r"(<string\b[^>]*\bname=[\"']([^\"']+)[\"'][^>]*>)([\s\S]*?)(</string>)")


def signature(value: str) -> list[tuple[int, str]]:
    result, implicit = [], 0
    for match in FORMAT.finditer(value):
        position, kind = match.groups()
        if kind in ("%", "n"):
            continue
        if position is None:
            implicit += 1
            position = str(implicit)
        result.append((int(position), kind))
    return sorted(result)


def entries(text: str) -> dict[str, ET.Element]:
    root = ET.fromstring(text)
    if root.tag != "resources":
        raise ValueError("Expected a resources root")
    result = {}
    for child in root:
        key = child.get("name")
        if child.tag != "string" or not key or key in result:
            raise ValueError(f"Unsupported or duplicate string: {key}")
        result[key] = child
    return result


def locale_paths(resources: Path) -> dict[str, Path]:
    tags = [node.get(ANDROID + "name") for node in ET.parse(resources / "xml/locales_config.xml").getroot()]
    paths = {}
    for tag in tags:
        if tag == "en":
            folder = "values"
        else:
            language, _, region = tag.partition("-")
            folder = "values-" + language + ("-r" + region if region else "")
        paths[tag] = resources / folder / "strings.xml"
    return paths


def validate(texts: dict[str, str]) -> dict[str, int]:
    default = entries(texts["en"])
    counts = {}
    for language, text in texts.items():
        translated = entries(text)
        for key, element in translated.items():
            if key not in default:
                raise ValueError(f"{language}: unknown default key {key}")
            if default[key].get("formatted") != "false":
                original = "".join(default[key].itertext())
                value = "".join(element.itertext())
                if signature(original) != signature(value):
                    raise ValueError(f"{language}: placeholder mismatch for {key}")
        counts[language] = len(translated)
    return counts


def android_text(value: str) -> str:
    value = value.replace("\\", "\\\\").replace("'", "\\'").replace('"', '\\"')
    value = value.replace("\n", "\\n").replace("\t", "\\t")
    if value.startswith(("@", "?")):
        value = "\\" + value
    return escape(value)


def patched_text(text: str, updates: dict[str, str], default_text: str) -> str:
    remaining = dict(updates)
    def replace(match):
        key = match.group(2)
        if key not in remaining:
            return match.group(0)
        return match.group(1) + android_text(remaining.pop(key)) + match.group(4)
    result = STRINGS.sub(replace, text)
    defaults = entries(default_text)
    additions = []
    for key, value in remaining.items():
        attributes = " ".join(name + "=" + quoteattr(value)
                              for name, value in defaults[key].attrib.items() if not name.startswith("{"))
        additions.append("    <string " + attributes + ">" + android_text(value) + "</string>")
    if additions:
        result = result.replace("</resources>", "\n".join(additions) + "\n</resources>")
    return result


def prepare(resources: Path, patch: dict | None = None) -> tuple[dict[str, Path], dict[str, str]]:
    paths = locale_paths(resources)
    texts = {tag: path.read_text(encoding="utf-8-sig") for tag, path in paths.items()}
    validate(texts)
    default_keys = entries(texts["en"])
    if patch is not None:
        if not isinstance(patch, dict):
            raise ValueError("Translation patch must be a language-to-key object")
        for language, updates in patch.items():
            if language not in paths or not isinstance(updates, dict):
                raise ValueError(f"Unsupported language or patch: {language}")
            for key, value in updates.items():
                if key not in default_keys or not isinstance(value, str) or not value.strip():
                    raise ValueError(f"Invalid translation: {language}/{key}")
                if len(default_keys[key]) or len(entries(texts[language]).get(key, [])):
                    raise ValueError(f"Edit styled strings directly in XML: {language}/{key}")
        for language, updates in patch.items():
            texts[language] = patched_text(texts[language], updates, texts["en"])
        # Validate every planned file before writing any language.
        validate(texts)
    return paths, texts


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="Validate without writing (the default)")
    parser.add_argument("--translations", type=Path, help="JSON: {language: {existing_default_key: text}}")
    target = parser.add_mutually_exclusive_group()
    target.add_argument("--write", action="store_true", help="Apply the validated patch to canonical XML")
    target.add_argument("--output-dir", type=Path, help="Write a preview resource tree")
    args = parser.parse_args()
    if args.check and (args.write or args.output_dir):
        parser.error("--check cannot write resources")
    if args.write and not args.translations:
        parser.error("--write requires an explicit translation patch")
    try:
        patch = json.loads(args.translations.read_text(encoding="utf-8-sig")) if args.translations else None
        paths, texts = prepare(RESOURCES, patch)
        for language, path in paths.items():
            destination = args.output_dir / path.relative_to(RESOURCES) if args.output_dir else path
            if args.output_dir or (args.write and texts[language] != path.read_text(encoding="utf-8-sig")):
                destination.parent.mkdir(parents=True, exist_ok=True)
                destination.write_text(texts[language], encoding="utf-8", newline="\n")
        print(json.dumps({"keys": validate(texts), "written": bool(args.write or args.output_dir)}, ensure_ascii=False))
        return 0
    except (ValueError, OSError, ET.ParseError) as error:
        print(str(error))
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
