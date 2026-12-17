# Spiral Abyss: Parkour Extension

일반 나선비경에서 원하는 층 전체를 파쿠르로 바꾸는 **Minecraft 1.20.1 Forge 애드온**입니다. 기본 1층은 첫 번째 도약 → 자수정 능선 → 노을의 징검다리 순서로 진행합니다. 각 코스에서 완주 시간에 따라 1~3별을 받고 한 층에서 최대 9별을 획득할 수 있습니다. 배경을 따로 지정하지 않으면 비경 바닥은 그대로 유지됩니다.

**[애드온 JAR 다운로드 · 1.1.0 테스트 빌드](https://github.com/F-iS-ma/SUNRISE-Spiral-Abyss---Parkour-Addon/raw/refs/heads/main/downloads/spiral_abyss_parkour-1.20.1-1.1.0.jar)** · [파일 목록](downloads/) · [SHA-256](downloads/SHA256SUMS.txt)

> 현재 빌드는 독립 테스트 41건과 원본 JAR의 Mixin 연동 검사를 통과했습니다. 전용 서버와 싱글플레이 실행은 아직 검증하지 못했습니다. 운영 서버에 적용하기 전에 월드 복사본에서 [테스트 절차](TESTING.md)를 확인하세요.

## AI 사용 안내

이 애드온의 기능 설계, 소스 코드와 테스트 작성, 예제 코스 제작, 사용 설명서 작성에 생성형 AI 도구인 OpenAI Codex를 사용했습니다.

## 원본 모드와의 관계

이 프로젝트는 [pla_is_me](https://github.com/PlaIsMe)가 제작한 [Spiral Abyss](https://github.com/PlaIsMe/SpiralAbyss)에 파쿠르 도전을 추가하는 **비공식 애드온**입니다. 원본 JAR은 애드온에 포함되지 않으며, **원본 모드가 없으면 실행되지 않습니다.**

[CurseForge에서 Minecraft 1.20.1용 Spiral Abyss Forge 1.0.9](https://www.curseforge.com/minecraft/mc-mods/spiral-abyss/files/9887318)를 내려받아 아래 표의 Architectury API 및 애드온과 함께 설치하세요.

## 필수 환경과 의존성 모드

Minecraft Java Edition **1.20.1**과 **Java 17**을 사용하세요. 아래 모드는 모두 Minecraft 1.20.1용 **Forge 버전**을 선택합니다.

| 구성 요소 | 필요한 버전 | 설치 위치 |
|---|---|---|
| [Minecraft Forge](https://files.minecraftforge.net/net/minecraftforge/forge/index_1.20.1.html) | 47.4.4 이상 47.x | 서버와 클라이언트의 모드 로더 |
| [Architectury API](https://www.curseforge.com/minecraft/mc-mods/architectury-api) | 9.2.14 이상 | 양쪽 `mods/` 폴더 |
| [Spiral Abyss 원본](https://www.curseforge.com/minecraft/mc-mods/spiral-abyss/files/9887318) | Forge 1.0.9 | 양쪽 `mods/` 폴더 |
| [이 파쿠르 애드온](downloads/spiral_abyss_parkour-1.20.1-1.1.0.jar) | 1.1.0 테스트 빌드 | 양쪽 `mods/` 폴더 |

## 설치하기

이미 Spiral Abyss 1.0.9가 실행된다면 **원본 JAR을 그대로 두고 애드온 JAR 한 개만 추가**하세요. 별도 데이터팩이나 맵 다운로드는 필요 없습니다.

1. 게임과 서버를 종료합니다. 전용 서버에서는 서버와 접속할 모든 클라이언트에 똑같이 설치합니다. 싱글플레이에서는 사용하는 게임 인스턴스 한 곳에 설치합니다.
2. 위 표의 필수 모드와 애드온을 각 `mods/` 폴더에 넣습니다. GitHub의 소스 ZIP은 설치 파일이 아닙니다.
3. 서버를 시작하거나 싱글플레이 월드를 엽니다. 처음 실행하면 `config/spiral_abyss_parkour/`에 설정과 예제 코스가 자동으로 생성됩니다.

**1.0.0에서 업데이트할 때** 기존 애드온을 빼고 1.1.0만 설치합니다. 원본과 설정 파일은 유지하세요. 이전 기본 배치는 내장 코스 3개가 모두 활성화되어 있으면 새 순서로 해석됩니다. 직접 지정한 부분 배치는 [업데이트 규칙](src/main/resources/defaults/README.md#배치와-선택)을 확인하세요.

## 플레이 방법

1. 일반 나선비경 1층의 도전을 시작합니다. 잠시 전망대에서 코스가 만들어지는 모습을 볼 수 있습니다. 배경을 지정했다면 중앙부터 무늬가 퍼지고, 발판은 출발점에서 목표 방향으로 나타납니다.
2. 자동으로 시작점에 이동한 순간부터 기록을 잽니다. 흰 화살표를 따라 노란 아치 아래로 이동하세요. 떨어진 사람만 현재 코스 처음으로 돌아가며 시간은 계속 흐릅니다.
3. 파티의 도착 조건을 채우면 기록이 확정되고 발판이 역순으로 사라집니다. 첫 두 코스가 끝나면 5초 대기 후 다음 코스로 이어집니다. 세 번째까지 완주하면 원본 보상 상자에서 보상을 수령하세요.

| 기본 완주 기록 | 코스별 별 |
|---|---|
| 60초 이내 | ★★★ |
| 60초 초과 ~ 120초 이내 | ★★ |
| 120초 초과 ~ 제한 시간 전 | ★ |

기본 제한 시간은 각 코스 300초이며 마감 틱에 도착하면 실패합니다. 발판 생성·철거와 다음 코스 대기 시간은 제외됩니다. 시간 기준은 코스별로 바꿀 수 있습니다. 파티는 도착 조건이 충족된 시점의 기록을 공유합니다.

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

### 직접 만든 배경 적용하기

배경은 선택 사항입니다. 비경 밖에서 바닥 무늬를 작게 만들면 자동으로 반복해서 비경에 맞춥니다.

1. 예를 들어 5×5 바닥 무늬의 **가운데 블록 위**에 서서 `/abyssparkour background easy_01 2`를 실행합니다. 마지막 숫자 2는 중심에서 각 방향으로 두 칸을 뜻합니다. 한 종류의 블록으로 채우려면 숫자를 생략하세요.
2. 입자로 표시된 테두리를 확인하고 `/abyssparkour save`를 실행합니다. 다시 고르려면 같은 명령으로 범위를 새로 잡거나 `/abyssparkour cancelbackground`로 취소합니다.
3. 비경에 혼자 들어가 도전 전에 `/abyssparkour preview easy_01`로 확인합니다. `/abyssparkour clearbackground easy_01`은 비경 밖에서 사용자 배경을 백업하고 해제합니다.

### 파쿠르 층 바꾸기

예를 들어 2층만 파쿠르로 운영하려면 서버의 `config/spiral_abyss_parkour/assignments.json`에 다음 내용을 저장합니다. 세 코스 ID의 순서가 곧 플레이 순서입니다.

```json
{
  "assignments": [
    {"floor": 2, "courses": ["easy_01", "normal_01", "hard_01"]}
  ]
}
```

`/abyssparkour validate`로 확인한 뒤 `/abyssparkour reload`를 실행합니다. 시작한 층은 기존 설정을 유지합니다. 지정하지 않은 층, 기본 설정에서 보스가 있는 층, 무한 모드는 원본 전투로 진행합니다.

직접 건축한 맵은 비경 밖에서 `/abyssparkour create sky_path`로 제작을 시작하세요. 영역, 시작점, 도착 구역과 낙하 높이를 지정한 뒤 `/abyssparkour save`로 JSON과 NBT를 함께 저장할 수 있습니다.

**[코스 제작·등록·교체 안내서](src/main/resources/defaults/README.md)** · [기본 배치 파일](src/main/resources/defaults/assignments.json) · [행동 제한 설정](src/main/resources/defaults/common.toml) · [검증 결과](TESTING.md)

<details>
<summary>개발자용 빌드 방법과 원본 연동 지점</summary>

## 소스 빌드

JDK 17과 인터넷 연결이 필요합니다. 프로젝트 루트의 `libs/`에 원본을 정확히 `SpiralAbyss-forge-1.20.1-1.0.9.jar`라는 이름으로 복사하세요. Gradle은 이를 compileOnly로 참조합니다. 원본을 풀거나 다시 압축하는 단계가 없습니다.

```sh
./gradlew clean build
```

Windows에서는 `gradlew.bat clean build`를 사용합니다. 출력은 `build/libs/spiral_abyss_parkour-1.20.1-1.1.0.jar`입니다. 기본 빌드는 ForgeGradle 6과 Minecraft 1.20.1 공식 매핑을 사용하며 마지막에 `reobfJar`를 실행합니다. 배포 전 아래 검사를 실행하세요. Python 도구는 3.11 이상을 사용합니다.

```sh
python3 tools/check_upstream.py libs/SpiralAbyss-forge-1.20.1-1.0.9.jar
python3 tools/check_addon.py build/libs/spiral_abyss_parkour-1.20.1-1.1.0.jar
python3 tools/generate_examples.py --check
./gradlew -PcoreOnly test
```

마지막 명령은 Forge와 원본 없이 핵심 로직만 검사합니다. 코스 생성 도구에서 `--check`를 생략하면 소스 트리의 기본 예제를 다시 씁니다.

## 버전 호환성과 연동 지점

대상은 제공된 1.0.9 배포 JAR입니다. [공개 소스 24e504d](https://github.com/PlaIsMe/SpiralAbyss/tree/24e504d5522c97c0befd3dee4b846728f38a9737)와 대조했습니다. [원본 데이터팩 가이드](https://github.com/PlaIsMe/SpiralAbyss/blob/1.20.1/docs/datapack-guide.md)는 원본의 전투와 챌린지 정의에 해당합니다. 이 애드온의 맵 배치에는 별도의 데이터팩이 필요 없습니다.

- `FloorController.startWave`에서 첫 웨이브가 시작될 때 설정을 보관합니다. 지정한 층의 세 웨이브 모두 `spawnStage`에서 소환을 취소합니다. 보스 보호는 층 전체에서 카테고리, 명시적 보스 목록과 웨이브 유형의 BOSS 그룹을 확인합니다.
- `FloorController.tick`은 원본의 참가자·평화로움 검사를 거친 후 파쿠르 진행 중에만 `FloorClock.tick` 직전에 분기합니다. 실제 플레이 틱에만 원본 시계를 한 번 차감하고 도착 조건을 검사합니다. `AbyssNetwork.previews`와 `FloorController.hudStatus`에서 해당 층의 목표와 별 기준을 표시합니다.
- 지형 복구 성공 후 코스 기록으로 산정한 별을 원본 `attemptStars`에 기록합니다. 중간 코스는 원본의 100틱 대기와 `reviveForNextWave()`를 적용합니다. 마지막은 원본 `complete()`를 한 번 호출합니다. 보상 제안은 `ArenaSession.completeChallenge`, 수령과 진행도 저장은 원본 상자 절차를 따릅니다. 몬스터별 추가 보상은 없습니다.
- `ArenaSession.containPlayer`의 최근 착지점 복귀를 해당 참가자에게만 대체합니다. `remove`와 `FloorController.cleanup`은 이탈과 종료 처리를 연결합니다. 판정 대상은 매 틱 원본의 `combatants()`입니다.
- `BossEnvironments`의 생명주기는 보스 엔티티에 매여 있고, `TerrainLayers`는 원본 상태를 메모리에 저장합니다. 애드온은 비경의 `AbyssArchitectureRepair.edit` 범위에서 별도 복구 파일과 함께 블록 상태 및 블록 엔티티를 처리합니다. 슬롯별 원본 복구에 실패하면 기록을 보존하고 해당 위치에 다시 덮어쓰지 않습니다.
- Forge 이벤트로 설치·파괴·이동 아이템·순간이동·낙하 피해를 제한합니다. 플레이어 충돌은 `Entity.push(Entity)`에 한정된 Mixin을 사용합니다. 1.0.9 이외의 버전은 클래스와 호출 위치를 다시 검증한 뒤 지원해야 합니다.

</details>
