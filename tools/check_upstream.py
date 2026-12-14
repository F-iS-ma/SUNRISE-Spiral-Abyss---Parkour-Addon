#!/usr/bin/env python3
"""Inspect a local Forge JAR without launching it. Requires Python 3.11+ and JDK 17+."""

import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys
import tomllib
from zipfile import BadZipFile, ZipFile

BASE = "com/pla/spiral_abyss/"
ENCOUNTER = BASE + "encounter/"
CONTROLLER = ENCOUNTER + "FloorController"
SESSION = BASE + "world/ArenaSession"
TRACKER = ENCOUNTER + "challenge/ChallengeTracker"
PLAYER = "Lnet/minecraft/server/level/ServerPlayer;"
LEVEL = "Lnet/minecraft/server/level/ServerLevel;"
RELEASE_SHA256 = "264defb385f3b23da9c5184f6339941286d173873614b529ad5c61df12bf5cd6"

# Compare the changed data files independently of whitespace, line endings and key order.
# 139bc21 (1.0.10 commit message) still declares version 1.0.9 in gradle.properties.
DATA_REVISIONS = {
    "fd0872c05790e1f83d303d15dbce7c18fbd084e6a3562880d09f4091d02d7343": "24e504d",
    "34275ddc46c6ad06e80ffa19a51cb255653001cdc5b98765ba7b061d6efe964e": "139bc21",
    "3e8cedae7e834c455a0cff6f6e5ef9478c0b963c3226538e04b96387ba3114b3": "6938b5a",
}


def metadata(jar):
    meta = tomllib.loads(jar.read("META-INF/mods.toml").decode("utf-8"))
    versions = [m["version"] for m in meta["mods"] if m["modId"] == "spiral_abyss"]
    if versions == ["${file.jarVersion}"]:
        manifest = jar.read("META-INF/MANIFEST.MF").decode("utf-8")
        versions = re.findall(r"(?im)^Implementation-Version: (\S+)", manifest)
    if meta["modLoader"] != "javafml" or versions != ["1.0.9"]:
        raise ValueError(f"Expected Forge spiral_abyss 1.0.9, got {meta['modLoader']} {versions}")
    deps = {d["modId"]: d["versionRange"] for d in meta["dependencies"]["spiral_abyss"]}
    print("Forge spiral_abyss 1.0.9", deps)
    if "1.20.1" not in deps["minecraft"] or "forge" not in deps or "architectury" not in deps:
        raise ValueError("Expected Minecraft 1.20.1, Forge and Architectury dependencies")

    names = [f"floor_{i}/floor" for i in range(1, 7)] + ["mob_pools/boss"]
    data = [json.loads(jar.read(f"data/spiral_abyss/{name}.json")) for name in names]
    digest = hashlib.sha256(json.dumps(data, sort_keys=True).encode()).hexdigest()
    revision = DATA_REVISIONS.get(digest, "unknown")
    print(f"Six floor definitions and boss pool: {digest} ({revision})")
    if revision != "24e504d":
        print("WARNING: data differs from the reference commit 24e504d", file=sys.stderr)


def disassemble(path, owner):
    proc = subprocess.run(
        ["javap", "-J-Duser.language=en", "-J-Dfile.encoding=UTF-8", "-p", "-s", "-c",
         "-classpath", str(path), owner.replace("/", ".")],
        capture_output=True, encoding="utf-8", errors="replace", timeout=60,
    )
    if proc.returncode:
        raise ValueError(proc.stderr.strip() or f"javap failed for {owner}")
    # Index actual members by name and JVM descriptor, keeping each method's code separate.
    headers = list(re.finditer(r"^  (\S.*);\n    descriptor: (\S+)", proc.stdout, re.M))
    members = {}
    for i, header in enumerate(headers):
        name = header[1].split("(")[0].split()[-1]
        end = headers[i + 1].start() if i + 1 < len(headers) else len(proc.stdout)
        members[name, header[2]] = (header[1].split(), proc.stdout[header.end():end])
    return members


def inspect(path):
    with path.open("rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    print("SHA-256:", digest)
    if digest != RELEASE_SHA256:
        print("WARNING: JAR bytes differ from the tested Forge 1.0.9 artifact", file=sys.stderr)
    with ZipFile(path) as jar:
        metadata(jar)

    errors = []

    def check(owner, expected, *, static=False):
        members = disassemble(path, owner)
        for name, descriptor in expected.items():
            flags, _ = members.get((name, descriptor), ([], ""))
            if not flags or ("static" in flags) != static:
                errors.append(f"Missing or incompatible member: {owner}.{name}:{descriptor}")
        return members

    controller = check(CONTROLLER, {
        "session": f"L{SESSION};", "floor": f"L{ENCOUNTER}data/FloorDefinition;",
        "clock": f"L{ENCOUNTER}FloorClock;", "catalog": "Ljava/util/function/Supplier;",
        "hudStatus": f"({PLAYER})L{BASE}network/AbyssNetwork$EncounterStatus;",
        "waveEnemies": "I", "waveIndex": "I", "attemptStars": "[I", "delayTicks": "I",
        "state": f"L{CONTROLLER}$State;", "challengeTracker": f"L{TRACKER};",
        "start": f"({PLAYER}Lnet/minecraft/world/phys/Vec3;)Z",
        "startWave": f"({PLAYER})Z", "spawnStage": f"({PLAYER})V",
        "tick": "()V", "complete": "()V", "cleanup": "()V", "close": "()V",
        "fail": "(Ljava/lang/String;)V", "currentFloor": "()I", "currentWave": "()I",
        "runId": "()Ljava/util/UUID;", "remainingTicks": "()I",
    })
    check(SESSION, {
        "combatants": "()Ljava/util/List;", "endless": "()Z", "host": "()Ljava/util/UUID;",
        "level": f"(){LEVEL}", "bounds": f"()L{BASE}world/ArenaBounds;",
        "reviveForNextWave": "()V", "endlessSeed": "(I)J",
        "containPlayer": f"({PLAYER})V", "remove": "(Ljava/util/UUID;)V",
        "contains": f"({PLAYER})Z", "isCombatant": f"({PLAYER})Z",
        "players": "()Ljava/util/List;", "controller": f"()L{CONTROLLER};",
        "looting": "()Z",
    })
    check(BASE + "world/AbyssParties", {"sessionFor": f"({PLAYER})L{SESSION};"})
    check(BASE + "network/AbyssNetwork", {"previews": f"({PLAYER})Ljava/util/List;"}, static=True)
    check(ENCOUNTER + "FloorClock", {"tick": "(Z)Z"})
    check(TRACKER, {"stars": "()I"})
    check(BASE + "event/AbyssArchitectureRepair", {"edit": f"({LEVEL}Ljava/lang/Runnable;)V"}, static=True)

    def calls(name, descriptor, *targets):
        _, body = controller.get((name, descriptor), ([], ""))
        invokes = re.findall(r"\binvoke\w+\s+.*?// (?:Interface)?Method (\S+)", body)
        invokes = [s.removeprefix(CONTROLLER + ".").replace('"', "") for s in invokes]
        previous = -1
        for target in targets:
            if invokes.count(target) != 1:
                errors.append(f"Expected one {target} in {name}, found {invokes.count(target)}")
            elif invokes.index(target) <= previous:
                errors.append(f"Unexpected invocation order for {target} in {name}")
            else:
                previous = invokes.index(target)

    calls("startWave", f"({PLAYER})Z", f"spawnStage:({PLAYER})V",
          f"{TRACKER}.<init>:(L{SESSION};Ljava/util/List;I)V", ENCOUNTER + "FloorClock.start:(I)V")
    calls("spawnStage", f"({PLAYER})V", ENCOUNTER + "WaveStages.advance:(Ljava/util/function/Function;)Z",
          BASE + "boss_enviroment/BossEnvironments.begin:(Ljava/util/Collection;)V")
    calls("tick", "()V", ENCOUNTER + "FloorClock.tick:(Z)Z", TRACKER + ".update:(I)V",
          ENCOUNTER + "EncounterReinforcements.discover:(Ljava/util/UUID;Ljava/util/function/Consumer;)V",
          ENCOUNTER + "WaveStages.complete:()Z", f"spawnStage:({PLAYER})V",
          TRACKER + ".stars:()I", "complete:()V")
    calls("complete", "()V", f"{SESSION}.completeChallenge:([IL{ENCOUNTER}data/FloorDefinition$Rewards;)V",
          SESSION + ".finishAttempt:()V")
    calls("fail", "(Ljava/lang/String;)V", "cleanup:()V")
    calls("close", "()V", "cleanup:()V")
    if errors:
        raise ValueError("\n".join(errors))
    print("OK: checked member descriptors and invocation order. Runtime behavior still requires testing.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jar", type=Path, help="Spiral Abyss Forge 1.20.1 version 1.0.9 JAR")
    try:
        inspect(parser.parse_args().jar.resolve())
    except (OSError, ValueError, BadZipFile, KeyError, TypeError, subprocess.TimeoutExpired) as exc:
        parser.exit(1, f"FAIL: {exc}\n")
