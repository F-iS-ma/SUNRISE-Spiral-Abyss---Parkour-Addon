# Spiral Abyss: Parkour Extension

나선비경의 원하는 층과 웨이브에 파쿠르 코스를 넣는 **Minecraft 1.20.1 Forge 애드온**입니다. 기본 설정에서는 1층의 첫 전투를 마치면 파쿠르가 시작되고, 목표에 도착하면 마지막 전투로 이어집니다.

**[애드온 JAR 다운로드 · 1.0.0 테스트 빌드](https://github.com/F-iS-ma/SUNRISE-Spiral-Abyss---Parkour-Addon/raw/refs/heads/main/downloads/spiral_abyss_parkour-1.20.1-1.0.0.jar)** · [파일 목록](downloads/) · [SHA-256](downloads/SHA256SUMS.txt)

> 현재 빌드는 독립 테스트 32건과 원본 JAR의 Mixin 연동 검사를 통과했습니다. 전용 서버와 싱글플레이 실행은 아직 검증하지 못했습니다. 운영 서버에 적용하기 전에 월드 복사본에서 [테스트 절차](TESTING.md)를 확인하세요.

## 필수 환경과 의존성 모드

Minecraft Java Edition **1.20.1**과 **Java 17**을 사용하세요. 아래 모드는 모두 Minecraft 1.20.1용 **Forge 버전**을 선택합니다.

| 구성 요소 | 필요한 버전 | 설치 위치 |
|---|---|---|
| [Minecraft Forge](https://files.minecraftforge.net/net/minecraftforge/forge/index_1.20.1.html) | 47.4.4 이상 47.x | 서버와 클라이언트의 모드 로더 |
| [Architectury API](https://www.curseforge.com/minecraft/mc-mods/architectury-api) | 9.2.14 이상 | 양쪽 `mods/` 폴더 |
| [Spiral Abyss 원본](https://www.curseforge.com/minecraft/mc-mods/spiral-abyss/files/9887318) | Forge 1.0.9 | 양쪽 `mods/` 폴더 |
| [이 파쿠르 애드온](downloads/spiral_abyss_parkour-1.20.1-1.0.0.jar) | 1.0.0 테스트 빌드 | 양쪽 `mods/` 폴더 |

## 설치하기

이미 Spiral Abyss 1.0.9가 실행된다면 **원본 JAR을 그대로 두고 애드온 JAR 한 개만 추가**하세요. 별도 데이터팩이나 맵 다운로드는 필요 없습니다.

1. 게임과 서버를 종료합니다. 전용 서버에서는 서버와 접속할 모든 클라이언트에 똑같이 설치합니다. 싱글플레이에서는 사용하는 게임 인스턴스 한 곳에 설치합니다.
2. 위 표의 필수 모드와 애드온을 각 `mods/` 폴더에 넣습니다. GitHub의 소스 ZIP은 설치 파일이 아닙니다.
3. 서버를 시작하거나 싱글플레이 월드를 엽니다. 처음 실행하면 `config/spiral_abyss_parkour/`에 설정과 예제 코스가 자동으로 생성됩니다.

## 플레이 방법

1. 평소처럼 일반 나선비경 **1층**에 입장해 **1웨이브**의 적을 처치합니다.
2. **2웨이브**가 시작되면 흰 화살표 방향으로 발판을 건너세요. 떨어진 사람만 현재 코스 시작점으로 돌아갑니다. 중간 체크포인트는 없습니다.
3. 기본 코스에서는 파티원 한 명이 노란 아치 아래 목표 구역에 들어가면 완료됩니다. 원본 대기 시간 후 **3웨이브** 전투가 시작됩니다.

원본의 제한 시간과 별 평가, 보상 상자 수령 절차가 유지됩니다. 처치가 필요한 별 조건은 파쿠르에서 자동으로 달성되지 않습니다. 무한 모드는 그대로 진행되며 기본 설정에서 보스 웨이브는 교체되지 않습니다.

| 내장 코스 ID | 이름 | 점프 수 | 완료 조건 |
|---|---|---:|---|
| `easy_01` | 첫 번째 도약 | 6 | `ANY` 한 명 도착 |
| `normal_01` | 자수정 능선 | 9 | `ALL` 유효 참가자 전원 도착 |
| `hard_01` | 노을의 징검다리 | 12 | `COUNT` 지정 인원 도착, 기본 1명 |

## 서버 관리자용 명령어

권한 레벨 2 이상이 필요합니다. 미리보기와 연습은 일반 비경에 혼자 들어가 도전을 시작하기 전에 사용하세요. 진행도와 보상에는 반영되지 않습니다.

| 명령어 | 용도 |
|---|---|
| `/abyssparkour list` | 등록된 코스 조회 |
| `/abyssparkour info easy_01` | 코스 설정 확인 |
| `/abyssparkour preview easy_01` | 코스 미리보기 |
| `/abyssparkour test easy_01` | 혼자 코스 연습 |
| `/abyssparkour stop` | 미리보기 또는 연습 종료 |
| `/abyssparkour validate` | 변경한 파일의 오류 확인 |
| `/abyssparkour reload` | 검증 후 새 설정 적용 |

### 층과 웨이브 바꾸기

기본 배치는 1층 2웨이브 한 곳입니다. 예를 들어 2층 1웨이브에서 자수정 능선만 사용하려면 서버의 `config/spiral_abyss_parkour/assignments.json`을 다음과 같이 저장하세요.

```json
{
  "assignments": [
    {"floor": 2, "wave": 1, "selection": "fixed", "courses": ["normal_01"]}
  ]
}
```

`/abyssparkour validate`로 확인한 뒤 `/abyssparkour reload`를 실행합니다. 진행 중인 도전은 기존 설정을 유지하며, 리로드에 실패하면 이전 설정으로 계속 운영됩니다.

직접 건축한 맵은 비경 밖에서 `/abyssparkour create sky_path`로 제작을 시작하세요. 영역, 시작점, 도착 구역과 낙하 높이를 지정한 뒤 `/abyssparkour save`로 JSON과 NBT를 함께 저장할 수 있습니다.

**[코스 제작·등록·교체 안내서](src/main/resources/defaults/README.md)** · [기본 배치 파일](src/main/resources/defaults/assignments.json) · [행동 제한 설정](src/main/resources/defaults/common.toml) · [검증 결과](TESTING.md)

<details>
<summary>개발자용 빌드 방법과 원본 연동 지점</summary>

## 소스 빌드

JDK 17과 인터넷 연결이 필요합니다. 프로젝트 루트의 `libs/`에 원본을 정확히 `SpiralAbyss-forge-1.20.1-1.0.9.jar`라는 이름으로 복사하세요. Gradle은 이를 compileOnly로 참조합니다. 원본을 풀거나 다시 압축하는 단계가 없습니다.

```sh
./gradlew clean build
```

Windows에서는 `gradlew.bat clean build`를 사용합니다. 출력은 `build/libs/spiral_abyss_parkour-1.20.1-1.0.0.jar`입니다. 기본 빌드는 ForgeGradle 6과 Minecraft 1.20.1 공식 매핑을 사용하며 마지막에 `reobfJar`를 실행합니다. 배포 전 아래 검사를 실행하세요. Python 도구는 3.11 이상을 사용합니다.

```sh
python3 tools/check_upstream.py libs/SpiralAbyss-forge-1.20.1-1.0.9.jar
python3 tools/check_addon.py build/libs/spiral_abyss_parkour-1.20.1-1.0.0.jar
python3 tools/generate_examples.py --check
./gradlew -PcoreOnly test
```

마지막 명령은 Forge와 원본 없이 핵심 로직만 검사합니다. 코스 생성 도구에서 `--check`를 생략하면 소스 트리의 기본 예제를 다시 씁니다.

## 버전 호환성과 연동 지점

대상은 제공된 1.0.9 배포 JAR입니다. [공개 소스 24e504d](https://github.com/PlaIsMe/SpiralAbyss/tree/24e504d5522c97c0befd3dee4b846728f38a9737)와 대조했습니다. [원본 데이터팩 가이드](https://github.com/PlaIsMe/SpiralAbyss/blob/1.20.1/docs/datapack-guide.md)는 원본의 전투와 챌린지 정의에 해당합니다. 이 애드온의 맵 배치에는 별도의 데이터팩이 필요 없습니다.

- `FloorController.startWave`에서 첫 웨이브 시작 시 설정을 보관합니다. `spawnStage`에서 지정된 웨이브의 소환만 취소하고 원본의 `ChallengeTracker`와 시계 초기화를 유지합니다. 보스 보호는 원본의 카테고리, 명시적 보스 목록과 웨이브 유형에 들어 있는 BOSS 그룹으로 판단합니다.
- `FloorController.tick`에서 시간 차감과 별 조건 갱신 뒤, `EncounterReinforcements.discover` 호출 직전에 파쿠르 진행을 판단합니다. 파쿠르 중에는 원본의 빈 몬스터 목록을 통한 완료 경로를 실행하지 않습니다.
- 1.0.9에는 별도의 공용 웨이브 완료 메서드가 없습니다. 지형을 복구한 후 원본 `challengeTracker.stars()`를 기록하고 중간이면 원본의 100틱 대기와 `reviveForNextWave()`를 적용합니다. 마지막이면 원본의 `complete()`를 한 번 호출합니다. 보상 제안은 `ArenaSession.completeChallenge`, 실제 수령과 진행도 저장은 원본의 상자 수령 절차에 맡깁니다. 처치 조건을 자동 충족시키지 않아 일부 전투 전용 별 조건은 파쿠르에서 달성하기 어렵습니다.
- `ArenaSession.containPlayer`의 최근 착지점 복귀를 해당 참가자에게만 대체합니다. `remove`와 `FloorController.cleanup`은 이탈과 종료 처리를 연결합니다. 판정 대상은 매 틱 원본의 `combatants()`입니다.
- `BossEnvironments`의 생명주기는 보스 엔티티에 매여 있고, `TerrainLayers`는 원본 상태를 메모리에 저장합니다. 애드온은 비경의 `AbyssArchitectureRepair.edit` 범위에서 별도 복구 파일과 함께 블록 상태 및 블록 엔티티를 처리합니다. 슬롯별 원본 복구에 실패하면 기록을 보존하고 해당 위치에 다시 덮어쓰지 않습니다.
- Forge 이벤트로 설치·파괴·이동 아이템·순간이동·낙하 피해를 제한합니다. 플레이어 충돌은 `Entity.push(Entity)`에 한정된 Mixin을 사용합니다. 1.0.9 이외의 버전은 클래스와 호출 위치를 다시 검증한 뒤 지원해야 합니다.

</details>
