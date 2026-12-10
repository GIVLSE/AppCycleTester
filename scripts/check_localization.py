#!/usr/bin/env python3
"""Check translated Android resource coverage, format signatures and Kotlin references."""
from pathlib import Path
from collections import Counter
import re
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1] / "app/src/main"
res = root / "res"
prefixes = ("ui_", "loc_", "extra_", "final_", "audit_")
fmt = re.compile(r"%(?:\d+\$)?[ds]|%%")
def formats(s):
    return Counter(fmt.findall(s))
def load(folder):
    result = {}
    for path in sorted((res / folder).glob("*.xml")):
        for node in ET.parse(path).getroot():
            if node.tag not in ("string", "plurals"):
                continue
            name = node.attrib["name"]
            if node.attrib.get("translatable") == "false":
                continue
            if name in result:
                raise AssertionError(f"{folder}: duplicate {name}")
            if node.tag == "string":
                result[name] = ("string", formats("".join(node.itertext())))
            else:
                items = {x.attrib["quantity"]: formats("".join(x.itertext())) for x in node}
                assert "other" in items, (folder, name)
                assert all(x == items["other"] for x in items.values()), (folder, name, items)
                if folder == "values-ru":
                    assert {"one", "few", "many", "other"} <= set(items), (folder, name)
                result[name] = ("plurals", items["other"])
    return result

base = load("values")
for folder in ("values-ru", "values-nb", "values-es", "values-pt-rBR", "values-de", "values-fr", "values-id", "values-hi", "values-vi", "values-tr", "values-ja"):
    localized = load(folder)
    assert localized.keys() == base.keys(), (folder, "missing", base.keys() - localized.keys(), "extra", localized.keys() - base.keys())
    for key, value in base.items():
        assert localized[key] == value, (folder, key, value, localized[key])
for path in root.rglob("*.kt"):
    for kind, name in re.findall(r"R\.(string|plurals)\.((?:ui_|loc_|extra_|final_|audit_)\w+)", path.read_text(encoding="utf-8")):
        assert name in base and base[name][0] == kind, (str(path), kind, name)
# An in-app language selector must not depend on Play downloading language splits.
gradle = (root.parent.parent / "build.gradle.kts").read_text(encoding="utf-8")
assert re.search(r"\blanguage\s*\{\s*enableSplit\s*=\s*false\s*\}", gradle), "AAB language splitting must be disabled"
manifest = ET.parse(root / "AndroidManifest.xml").getroot()
android = "{http://schemas.android.com/apk/res/android}"
activity = next(x for x in manifest.findall("application/activity") if x.get(android + "name") == ".MainActivity")
assert {"locale", "layoutDirection"} <= set(activity.get(android + "configChanges", "").split("|")), "MainActivity must handle locale changes"
print(f"PASS: {sum(k == 'string' for k, _ in base.values())} translated strings, {sum(k == 'plurals' for k, _ in base.values())} plurals, 12 locales; references and formats checked")
