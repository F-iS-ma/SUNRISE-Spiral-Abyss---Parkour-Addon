#!/usr/bin/env python3
"""Check a packaged add-on using Python 3.11+, independent of a Minecraft installation."""
import argparse
import gzip
import hashlib
import json
import tomllib
from pathlib import Path
from zipfile import ZipFile

MOD = "spiral_abyss_parkour"
PACKAGE = "dev/abyss/parkour/"


def require(condition, description):
    if not condition:
        raise ValueError(description)


def verify(path):
    with ZipFile(path) as jar:
        require(jar.testzip() is None, "corrupt archive")
        require(len(jar.namelist()) == len(set(jar.namelist())), "duplicate files")
        metadata = tomllib.loads(jar.read("META-INF/mods.toml").decode())
        require(metadata["mods"][0]["modId"] == MOD, "wrong mod ID")
        deps = {d["modId"]: d["versionRange"] for d in metadata["dependencies"][MOD] if d["mandatory"]}
        require(deps.get("spiral_abyss") == "[1.0.9]", "wrong Abyss dependency")
        mixins = MOD + ".mixins.json"
        require("MixinConfigs: " + mixins in jar.read("META-INF/MANIFEST.MF").decode(), "Mixin registration")
        for name in json.loads(jar.read(mixins))["mixins"]:
            jar.getinfo(PACKAGE + "mixin/" + name + ".class")
        classes = [f for f in jar.namelist() if f.endswith(".class")]
        for name in classes:
            require(name.startswith(PACKAGE), "unexpected class " + name)
            require(int.from_bytes(jar.read(name)[6:8], "big") == 61, "expected Java 17 " + name)
        require(b"m_8999_" in jar.read(PACKAGE + "Round.class"), "expected production teleportTo symbol")
        require(not any(n.endswith(".jar") for n in jar.namelist()), "unexpected embedded JAR")
        strings = [json.loads(jar.read(f"assets/{MOD}/lang/{locale}.json")) for locale in ("ko_kr", "en_us")]
        require(strings[0].keys() == strings[1].keys(), "translation key mismatch")
        for key, value in strings[0].items():
            require(value.count("%s") == strings[1][key].count("%s"), "placeholder mismatch " + key)
        root = Path(__file__).resolve().parents[1] / "src/main/resources/defaults"
        for source in root.rglob("*"):
            if source.is_file():
                actual = jar.read("defaults/" + source.relative_to(root).as_posix())
                require(actual == source.read_bytes(), "resource mismatch " + source.name)
                if source.suffix == ".nbt":
                    require(gzip.decompress(actual).startswith(b"\x0a"), "invalid root tag")
        print(f"Verified {len(classes)} Java 17 classes, {len(strings[0])} locale pairs, dependencies, Mixin manifest and bundled defaults")
        print("SHA-256", hashlib.sha256(path.read_bytes()).hexdigest())


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jar", type=Path)
    verify(parser.parse_args().jar)
