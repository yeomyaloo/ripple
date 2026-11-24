# 리플을 내 프로그램에서 쓰기 (개발자용)

리플은 화면·채팅 말고도 **내 프로그램 안에서 불러 쓸 수 있습니다.** 도구 이름과 인자는 MCP·API 와 같습니다 (`ripple-spec/tools.yaml`, 17개).

| 방법 | 언제 | 예제 |
|---|---|---|
| Java 라이브러리 | Java/Spring 프로그램에 넣을 때. `ripple.jar` 하나만 있으면 됨 (Jackson 등 포함) | `java/RippleLibraryExample.java` |
| 명령줄(JSON) | 파이썬·노드·셸 등 어떤 언어든. 결과는 JSON | `python/ripple_cli_example.py` |
| MCP 서버 | Claude 말고 다른 AI 도구·에이전트 프레임워크에 꽂을 때 | `java -jar ripple-core/target/ripple.jar mcp --root <ripple 폴더>` |

## Java 라이브러리 (ripple 폴더에서)

```bat
runtime\bin\javac.exe -cp ripple-core\target\ripple.jar -d examples\out examples\java\RippleLibraryExample.java
runtime\bin\java.exe -Dsun.stdout.encoding=UTF-8 -cp "ripple-core\target\ripple.jar;examples\out" RippleLibraryExample .
```

Maven 프로젝트에 넣으려면 한 번 등록하고 의존성을 추가합니다.

```bat
mvn install:install-file -Dfile=ripple-core\target\ripple.jar -DgroupId=com.ripple -DartifactId=ripple-core -Dversion=0.2.0 -Dpackaging=jar
```

```xml
<dependency><groupId>com.ripple</groupId><artifactId>ripple-core</artifactId><version>0.2.0</version></dependency>
```

핵심 코드:

```java
RippleEngine engine = new RippleEngine(new Spec(Path.of("ripple 폴더")), Path.of("기록 폴더"), Clock.systemDefaultZone());
RippleTools ripple = new RippleTools(engine, "lib");
JsonNode s = ripple.call("ripple_start_session", Json.obj().put("request", "회원 목록에 전화번호도 보여 주세요"));
// AI 판단 4단계는 ripple.call("ripple_submit", ...) 로 내고, 리플이 검사·계산한다
```

## 명령줄 (어떤 언어든)

```bat
runtime\bin\java.exe -jar ripple-core\target\ripple.jar tool ripple_list_crs "{}" --root . --work <기록 폴더>
```

세션은 `--work` 폴더에 저장되어 다음 호출로 이어집니다. 파이썬 예제: `python examples/python/ripple_cli_example.py`

## 확인한 것 (2026-11-24)

- Java 예제: 컴파일·실행 → 변경요청 20건, 문장으로 세션 시작, 지식 검색 원문·위치, 잘못된 제출은 거부 사유 2개
- Maven: `install:install-file` 후 별도 프로젝트에서 의존성으로 컴파일 성공
- 파이썬 예제: 목록 20건, CR-005 세션 시작, 고칠 곳 후보 조회
