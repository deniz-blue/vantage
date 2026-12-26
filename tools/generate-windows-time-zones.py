#!/usr/bin/env python3
import pathlib
import urllib.request
import xml.etree.ElementTree as ElementTree

CLDR_RELEASE = "release-49-1"
SOURCE = f"https://raw.githubusercontent.com/unicode-org/cldr/{CLDR_RELEASE}/common/supplemental/windowsZones.xml"
TARGET = pathlib.Path(__file__).resolve().parent.parent / "openevnt/src/commonMain/kotlin/directory/evnt/convert/WindowsTimeZones.kt"

with urllib.request.urlopen(SOURCE, timeout=60) as response:
    document = ElementTree.parse(response)

entries = [
    f'    "{zone.get("other")}" to "{zone.get("type").split()[0]}",\n'
    for zone in document.iter("mapZone")
    if zone.get("territory") == "001"
]
TARGET.write_text(
    "package directory.evnt.convert\n\n"
    "internal val ianaZoneIdByWindowsZoneId = mapOf(\n" + "".join(entries) + ")\n"
)
print(f"{len(entries)} zones from CLDR {CLDR_RELEASE}")
