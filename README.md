# ProperTee2 for Java (Java 25 · virtual-thread runtime)

`propertee2-java`는 [ProperTee](https://github.com/flatide/ProperTee) 언어의 **완전 협력형(fully-cooperative) 런타임**이다. [`propertee-java`](https://github.com/flatide/propertee-java) v1(Java 7/8, stepper 기반)이 남긴 eager seam을 **Java 25 virtual thread(Project Loom) 코루틴**으로 근본 해결한다. 값/타입/스코프/에러 메시지 의미는 **스펙에 고정**된다. 현재는 **스펙 v0.31.0**(서식 출력의 숫자 모양 `{0.00}`·`{#,##0}`, 새 `TEXT`와 `ALIGN_LEFT`·`ALIGN_RIGHT`·`ALIGN_CENTER`; ProperTee [`LANGUAGE.md`](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#changelog) changelog)을 구현한다. 스케줄링(중단/협력)은 v1의 eager seam을 제거한 완전 협력형이다.

- **베이스라인:** Java 25 LTS, **stable API만** (virtual threads + `ScopedValue`). `StructuredTaskScope`는 25에서도 preview라 회피 — `multi`는 hand-roll. **preview 의존 0.**
- **상태:** **conformance 스위트 192/192 통과** (byte-for-byte, deterministic). 0.60.0은 스펙 v0.45.0을 구현한다: `PROGRESS(value)` — 스레드가 자기 진행 상황을 알린다. 값은 무엇이든 되고(수, `"2/3"`, 객체) 앞의 값을 대신하며, `multi` 블록의 monitor가 스레드 정보의 새 필드 `progress`로 읽는다(`result.key.value.progress` — 알린 적이 없으면 `{}`, 워커가 끝난 뒤에도 남는다). monitor 본문에서 부르면 그 블록을 실행하는 스레드의 진행 상황이고, `multi` 밖에서는 메인 스레드의 것이다. 호스트는 `Interpreter.ThreadObserver.progress(id, value)`로, 파사드에서는 `ThreadContext.progress`와 `SchedulerListener.onThreadUpdated`로 받는다. monitor에서 스레드 정보 객체를 통째로 출력·비교·순회하던 스크립트는 새 필드를 만난다. 0.59.0은 스펙 v0.44.0을 구현한다: 파일 인코딩 목록이 닫혔다 — 어느 런타임에서나 인코딩은 `UTF-8`·`US-ASCII`·`ISO-8859-1`·`windows-1252`·`EUC-KR`·`CP949` 여섯이고, 이름은 이 여섯과 `UTF8`·`ASCII`·`LATIN1`·`CP1252`·`MS949` 열하나뿐이다(대소문자는 가리지 않는다). 0.57.0과 0.58.0이 받던 JDK의 다른 charset(`Shift_JIS`, `GBK`, `Big5` 등)과 여섯의 다른 별칭(`l1`, `ISO8859-1`, `euckr`, `ksc5601`, `windows-949` 등)은 이제 모르는 이름과 같은 에러다(`READ_FILE() unsupported encoding 'Shift_JIS'`) — 스크립트가 쓴 이름이 Java·Rust·JavaScript 런타임마다 달리 통하던 것을 없앤다. 목록에 없는 인코딩의 파일은 전처럼 `ISO-8859-1`로 바이트 그대로 읽고 다시 쓸 수 있다. 0.58.0은 언어 변경 없이 디버거 쪽 CLI를 스크립트 모드에 맞춘다: `--show-shell`이 `--dap`에서도 동작해 `SHELL` 명령의 출력이 실행되는 동안 category `stderr`의 `output` 이벤트로 나가고, `--show-result`가 `-i`·REPL·`--dap`에서도 동작해 세션이 실행하는 스크립트마다 결과값 줄이 뒤따르며, REPL의 에코와 DAP의 evaluate 결과·변수 값이 `PRINT` 표시형 대신 JSON으로 나온다(`a = {"test": "hello"}`의 `a`는 `{"test":"hello"}`, 문자열은 `"hello"`). 두 옵션은 `--dap`이 있는 명령줄에서 읽는다. 0.57.0은 스펙 v0.43.0을 구현한다: 텍스트 파일 내장 함수 `READ_FILE`·`READ_LINES`·`FILE_LINES`·`WRITE_FILE`·`WRITE_LINES`·`APPEND_FILE`이 마지막 인자로 파일의 인코딩을 받는다 — `READ_FILE(path, "EUC-KR")`, `WRITE_FILE(path, text, "EUC-KR")`, `READ_LINES(path, "CP949")` — 그래서 오래된 시스템이 쓴 UTF-8이 아닌 파일을 읽고, 고쳐서 원래 인코딩으로 다시 쓰거나 다른 인코딩으로 바꿔 쓸 수 있다. 인코딩은 `UTF-8`(기본값)·`US-ASCII`·`ISO-8859-1`(어떤 파일이든 읽고 바이트 그대로 다시 쓴다)·`windows-1252`·`EUC-KR`·`CP949`이고, 그 밖의 이름은 받지 않는다(`READ_FILE() unsupported encoding 'UTF-16'`) — 0.57.0과 0.58.0은 JDK의 다른 charset(`Shift_JIS`, `GBK`, `Big5` 등)도 받았고, 0.59.0에서 스펙 v0.44.0대로 이 여섯만 남았다. `CP949`는 JDK가 그 이름을 붙여 둔 IBM 코드 페이지가 아니라 Windows의 것이다. 도중에 바뀌는 것은 없다: 인코딩으로 유효하지 않은 파일은 유효하지 않은 첫 줄을 알리는 error Result이고(`READ_FILE() cannot read '...': line 3 is not valid EUC-KR`), 인코딩에 없는 문자가 든 텍스트는 쓰지 않으며 파일은 그대로 남는다(`WRITE_FILE() cannot write '...': '한' (U+D55C) is not in ISO-8859-1`). UTF-8도 같다 — CLI는 JDK의 `Input length = 1` 대신 `line 3 is not valid UTF-8`을 돌려주고, TeeBox가 쓰는 v1 provider는 유효하지 않은 바이트를 U+FFFD로 바꿔 성공하던 것과 `READ_FILE`을 줄들로 다시 이어 붙이던 것(`\r\n`이 `\n`이 되고 마지막 줄바꿈이 빠졌다)을 고쳐 스펙대로 읽는다. 호스트는 `value/TextEncoding`으로 같은 방식으로 변환하고, 파일을 가상화하거나 제한하는 provider는 새 기본 메서드 `writeBytes(path, bytes, append)`를 `readAt`처럼 재정의해야 한다. 0.56.0은 스펙 v0.42.0을 구현한다: `LIST_DIR`·`LIST_DIR_NAMES`의 `pattern`에 패턴 여러 개를 `,`나 `;`로 구분해 넣을 수 있다 — `LIST_DIR("/some", "*.txt, *.png")`는 이름이 그중 하나에라도 맞는 항목을 이름순으로 한 번씩 남긴다. 구분자 바로 앞뒤의 공백은 어느 패턴에도 속하지 않고, `{a,b}` 대안과 `[...]` 집합 안에서는 아무것도 패턴을 나누지 않으며, 이름에 든 `,`·`;`에 맞추려면 `\,`·`\;`로 쓴다(중괄호·대괄호 밖에서 이 문자를 이름의 문자로 쓰던 패턴만 동작이 바뀐다). 그중 하나가 비어 있으면(`"*.txt,"`) error Result다. 전에는 한 군데만 다른 패턴을 `"*.{txt,png}"`로 쓰거나 디렉터리를 두 번 나열해야 했다. 호스트는 `host/NamePattern`으로 같은 방식으로 나누고 맞춰 본다. 0.55.0은 언어 변경 없이 CLI에 `--show-result`를 더한다: 스크립트를 평소처럼 실행하고, 끝나면 `--result-only`가 찍는 결과값 줄 — 최상위 `return` 값, 없으면 마지막 `result` 전역, 둘 다 없으면 `{}`를 JSON 한 줄로 — 을 stdout의 마지막 줄로 덧붙인다. `PRINT` 출력, 에러 줄, 종료 코드는 그대로이고, 실패한 실행에는 `onerror` 핸들러가 돌려준 값이 있을 때만 덧붙인다. 0.54.0은 언어 변경 없이 CLI에 `--check`를 더한다: 스크립트를 실행하지 않고 실행이 첫 문장 전에 하는 일 — 파싱, 로드 시점 규칙, import 검사 — 까지만 해서, 실행될 스크립트면 아무것도 찍지 않고 종료 코드 0, 아니면 실행이 멈췄을 에러를 실행과 같은 문구로 stderr에 쓰고 종료 코드 1로 끝난다. 호스트는 `Engine.check(source)`로 같은 검사를 한다. Rust 런타임(propertee2-rust 0.6.0)에 먼저 들어간 옵션이고, 두 구현의 출력은 바이트 단위로 같다. 0.53.0은 스펙 v0.41.0을 구현한다: `null`은 일곱 번째 타입이 아니라 빈 객체 `{}`를 JSON이 쓰는 방식으로 적은 것이다 — `{}`에서 되는 것은 `null`에서도 되고(`null == {}`는 `true`, `TYPE_OF(null)`은 `"object"`, `LEN(null)`은 `0`, `null`을 도는 loop는 한 번도 돌지 않으며, 멤버를 쓰면 보통 객체가 된다), 표시와 JSON만 `null`이라고 쓴다. 이 표기는 대입·인자·반환값·컨테이너를 거쳐도 값을 따라가므로 JSON은 전처럼 왕복한다. 호스트 API에서는 `JsonNull.NULL`이 엔트리 없는 불변 `Map`이 되었다(여전히 하나뿐인 객체다). 0.52.1은 새 스펙 버전 없이 스펙 v0.40.0에 릴리스 뒤 명시된 규칙을 따른다: 스레드 함수가 끝나는 곳과 `onstop` 블록이 끝나는 곳도 멈춤 지점이다 — 스레드가 마지막 문장이나 `return`에서 스스로 요청한 멈춤(`return STOP_THREAD("me", "giving up")`, `data = load() otherwise return STOP_THREAD("me", "no input")`)은 함수가 먼저 돌아오면서 사라져, 이유도 `onstop` 블록도 없이 `"done"`(`ok: true`)으로 끝났다. 이제 `"stopped"`로 끝나고 함수가 돌려준 값은 버려진다. `thread a: STOP_THREAD("a")`도 멈춘 것으로 끝나고, `onstop` 블록이 `return [KILL_THREAD("me"), 5]`로 자신을 kill하면 그 값 대신 STOP의 메시지가 남는다. 다른 스레드·monitor·호스트가 보낸 멈춤은 원래 사라지지 않았다. 0.52.0은 스펙 v0.40.0을 구현한다: 실패와 멈춤에 반응하는 블록이 한 단어 키워드가 되어 `onerror 이름 do ... end`, `onstop 이름 do ... end`로 쓰고, 이름이 일어난 일을 받는다 — `onerror`는 에러(`message`·`line`·`column`·`source`), `onstop`은 멈춤의 메시지. `on error`·`on stop`처럼 `on` 뒤에 이름이 오던 형태는 문법이 어떤 단어든 받아서 `on test do` 같은 오타를 로드 시점에야 잡았는데, 이제 파서가 바로 거부한다. `on`은 다시 평범한 이름이고 `_ERROR`는 없어졌다. `STOP_THREAD`·`KILL_THREAD`는 키 하나나 키 배열과 멈추는 이유를 받아(`STOP_THREAD(["report", "export"], "disk full")`) 여러 스레드를 한 호출로 같은 순간에 멈추고, 멈춘 항목의 값은 정리 블록이 돌려준 값이 없으면 `{}` 대신 그 이유(이유가 없으면 누가 멈췄는지)다. 0.51.0은 스펙 v0.39.0을 구현한다: `multi` 블록의 스레드가 다른 스레드를 끝낼 수 있다 — 워커나 monitor에서 부르는 `STOP_THREAD(key, ...)`는 `limit` 아래 차례를 기다리던 스레드를 시작하지 않게 하고, 실행 중인 스레드는 다음 멈춤 지점(문장·루프 반복의 끝, `SLEEP`은 즉시, `SHELL` 명령은 kill)에서 그 함수의 마지막 문장인 `on stop do ... end` 블록을 거쳐 끝낸다. 블록은 멈춘 순간의 함수 scope에서 실행되고, 돌려준 값이 항목의 값이 된다(`{status: "stopped", ok: false, value}`). `KILL_THREAD(key, ...)`는 블록 없이 끝낸다 — 협력 스케줄링이라 둘은 같은 지점에서 멈추고, 차이는 정리 블록뿐이다. 전에는 작업 하나가 실패해도 그 작업에 기대던 작업이 그대로 시작했고, 실행 중인 작업은 기다릴 수밖에 없었다. 호스트는 `ProperTeeInterpreter.stopThread(threadId, kill)`로 실행 밖에서 워커 하나를 같은 방식으로 멈추고(TeeBox의 스레드 표), 리스너는 그 스레드를 `ThreadState.STOPPED`로 본다. `on` 뒤에 `error`도 `stop`도 아닌 단어가 오면 메시지가 `Expected 'error' or 'stop' after 'on'`으로 바뀐다. CLI의 `SHELL` 명령 kill은 `/bin/sh`만이 아니라 명령이 띄운 프로세스까지 끝낸다. 0.50.0은 스펙 v0.38.0을 구현한다: `HAS_KEY(obj, key, ...)`가 키를 여러 개 받아 중첩된 데이터를 따라가고(모든 단계가 있을 때만 `true`; 수·문자열·불리언·`null` 안으로 들어가는 단계는 에러가 아니라 `false`), 새 `GET(obj, key, ...)`이 같은 방식으로 읽어 Result를 돌려준다 — 있으면 그 값(객체·배열도 사본으로 통째로), 없으면 처음으로 없는 단계를 알리는 에러(`GET() b.c.d does not exist`)여서 `timeout = GET(config, "http", "timeout") otherwise 30`처럼 쓴다. 전에는 `a.b.c.d`를 읽을 수 있는지 알려면 단계마다 확인해야 했다 — `HAS_KEY`는 객체 하나만 보았고, 없는 멤버를 읽는 것은 `otherwise`가 받지 않는 런타임 에러다. 문자열 키는 객체의 멤버, 정수 키는 배열의 위치(1부터)다. 기존 `HAS_KEY` 호출에서는 두 번째 뒤의 인자가 무시되지 않고 따라가진다. 0.49.0은 언어 변경 없이 REPL 디버거에 `:list`를 더한다: `debug>` 프롬프트에서 `:list`(`:l`)가 멈춘 줄과 그 앞뒤 다섯 줄을, `:list all`이 소스 전체를 보여 준다 — 전에는 `pt>` 프롬프트에서만 볼 수 있어서, 멈춘 곳의 코드를 보려면 디버거를 나가야 했다. 0.48.0은 언어 변경 없이 CLI에 `--show-shell`을 더한다: `SHELL` 명령의 출력을 명령이 실행되는 동안 stderr에 줄 단위로 보여 준다 — 전에는 명령이 끝나고 스크립트가 `PRINT`해야 화면에 나왔다. `SHELL()`이 돌려주는 값과 stdout은 그대로다. 0.47.0은 언어 변경 없이 런타임의 두 가지를 바꾼다. 스크립트 함수 호출은 64단계까지 겹칠 수 있고, 65번째가 될 호출은 그 자리에서 런타임 에러(`Function calls exceeded maximum depth (64). Check for a function that calls itself without end.`)다 — 스펙은 재귀 깊이를 런타임에 맡기는데 이 런타임에는 제한이 없어서, 끝없이 자신을 부르는 함수는 Java 스택이 넘칠 때까지, 호출마다 다른 워커에게 차례를 넘기는 형태라면 힙이 찰 때까지 돌았다. 깊이는 import한 모듈 함수와 `multi` 워커로도 이어진다. 그리고 `multi` 워커 안에서 난 Java `Error`(클래스 초기화에 실패한 호스트 함수 등)는 그 스레드의 에러가 된다 — 전에는 워커를 빠져나가 결과 항목이 `"running"`으로 남은 채 실행이 완료됐다. 0.46.1은 언어 변경 없이 실행 중단(abort)을 고친다: 중단된 실행은 새 일을 시작하지 않는다 — `multi ... limit K`에서 차례를 기다리던 워커가 중단 뒤에 투입되어 첫 문장(`SLEEP`·`SHELL`)을 끝까지 실행하던 문제와, 중단과 거의 동시에 시작된 `SLEEP`·호스트 호출이 끝까지 가던 문제를 고쳤다(TeeBox에서는 `multi ... limit` 실행을 한 번 취소해도 RUNNING으로 남았다). 0.46.0은 스펙 v0.37.0을 구현한다: import 바로 뒤의 `on error do ... end`는 실행이 런타임 에러로 멈출 때 기록·알림·보고할 한 곳이다 — try/catch가 아니라 에러가 먼저 보고된 뒤 핸들러가 실행되고, 핸들러가 `return`한 값은 실패와 함께 호스트에 간다(`TeeError.handler()`). 문장 끝의 `otherwise`는 왼쪽 Result가 실패했을 때 대신 쓸 값이나 할 일(`continue`·`break`·`return`·실패에 이름을 붙이는 블록)을 말한다. `on`과 `otherwise`는 예약어가 되고, 값이 다음 줄에서 시작하는 `return`과 같은 함수 본문에 루프가 없는 `break`·`continue`는 로드 시점에 거부된다. 모든 런타임 에러는 위치를 가지며(내장 함수는 호출 위치) 열은 1부터 센다. monitor 본문의 `return`은 그 iteration만 끝내고, monitor 간격은 설정 단계 전에 검사한다. CLI는 런타임 에러 뒤 종료 코드 1로 끝난다. 0.45.0은 스펙 v0.36.0을 구현한다: 수는 항상 유한하다 — 약 1.8×10³⁰⁸을 넘는 소수 계산은 `Infinity` 대신 `Number overflow: the result is too large to represent` 에러이고, `Infinity`나 `NaN`이 든 호스트 값(props, 주입 전역, 외부 함수·raw 내장 함수 결과)은 들어오는 곳에서 거부된다. 전에는 `FLOOR(NaN)`이 `0`, `NaN == NaN`이 `true`처럼 JavaScript 런타임과 달랐다. `SUM`·`MAX`·`MIN`은 스프레드시트처럼 배열을 받아(`MIN(prices)`), 최솟값을 찾으려고 큰 시작값을 넣을 필요가 없다. 음수 `SLEEP`은 에러다. 0.44.0은 스펙 v0.35.0을 구현한다: `JSON_PARSE`·`READ_JSON_FILE`은 `1e999`처럼 표현할 수 없을 만큼 큰 수를 `Infinity`로 들이지 않고, 첫 번째 그런 수와 위치를 알리는 에러 Result(`JSON_PARSE() value.rows.2.size is a number too large to represent`)를 돌려준다 — 전에는 조용히 들어와 나중에 JSON으로 다시 쓸 때에야 실패했다. JSON 파서는 RFC 8259대로만 읽는다: 잘못된 수(`1e`, `[1, 2e]`)나 `\u` 이스케이프, 아주 깊은 중첩은 Java 예외로 실행 전체를 끝냈고, `01`·`.5`·`1.`, 유니코드 공백, 문자열 안의 제어 문자는 JavaScript 런타임과 달리 받아들였는데, 이제 모두 `Invalid JSON: …` 에러 Result다. 중첩은 1000단계까지다. 루프 반복 상한 에러는 어떤 루프든 `Use 'loop ... infinite do'`를 안내한다(전에는 `loop condition infinite do`). 0.43.0은 스펙 v0.34.0을 구현한다: `SUBSTRING`·`SLICE`의 시작은 1 이상의 정수, 길이·개수는 0 이상의 정수여야 하고 배열·문자열 인덱스는 정수여야 한다 — 전에는 `SUBSTRING("hello", 0, 3)`이 조용히 `"hel"`이 되고 인덱스 `1.5`가 `1`로 잘려, 위치 계산의 실수가 드러나지 않았다. 이제는 그 줄에서 `SUBSTRING() start must be an integer of 1 or more`, `Array index must be an integer` 같은 에러로 멈춘다. 끝을 넘는 위치는 전처럼 덜 나올 뿐이고, 문자열 인덱스 에러는 `String index …`라고 말한다. 또 `RANDOM(min, max)`가 구간이 2⁵³을 넘을 때 정수를 건너뛰던 문제(전체 범위에서 홀수만 나왔다)와, 호스트가 `variables`로 넣은 범위 밖 `Long`이 정수 연산에 들어가던 문제(`Long.MAX_VALUE + Long.MAX_VALUE`가 `-2`)를 고쳤다 — 이제 props처럼 소수로 바뀐다. 0.42.0은 스펙 v0.33.0을 구현한다: 정수가 32비트(±2,147,483,647)에서 ±9,007,199,254,740,991(2⁵³ − 1)로 넓어져, 2 GiB가 넘는 파일 크기 합계를 `0`에서 시작해도 되고 1 TiB를 그대로 쓸 수 있다 — 범위 안의 정수는 소수로도 정확하고 JSON 리더들이 똑같이 읽는 범위다. 넘침은 여전히 에러이고 메시지가 한계를 알려 준다(`Integer overflow: the result is outside ±9,007,199,254,740,991`). `MILTIME()`과 파일 크기·시각은 정수가 되고, `RANDOM`은 범위 끝까지의 경계를 받으며(전에는 32비트에서 잘렸다), `SUBSTRING`·`SLICE`의 큰 위치는 끝에 맞춰진다(전에는 값이 돌아 빈 결과). 호스트가 받는 정수는 32비트 안이면 전처럼 `Integer`, 넘으면 `Long`이다. 0.41.0(스펙 v0.32.0): JSON에는 `Infinity`·`-Infinity`·`NaN`을 쓸 방법이 없으므로, `JSON_FORMAT`·`WRITE_JSON_FILE`·문자열이 아닌 HTTP 요청 본문은 그런 수를 만나면 처음 만난 수와 그 위치(`JSON_FORMAT() value.rows.2.rate is Infinity, which JSON cannot represent`)를 알리는 런타임 에러로 실패한다 — 전에는 JSON 리더가 읽지 못하는 토큰 `Infinity`를 썼다 — 그리고 `--result-only`도 그런 결과를 stderr에 알리고 exit 1로 끝난다. 0.40.0(스펙 v0.31.0)에서는 `FORMAT`·`PRINTF`의 자리 표시가 Python식 `{:spec}` 대신 스프레드시트와 같은 숫자 모양을 받는다 — `{0.00}`은 소수 둘째 자리, `{#,##0}`은 천 단위 쉼표, `{000}`은 0 채우기, `{0.0%}`는 퍼센트 — 새 `TEXT(n, pattern)`은 수 하나를 그 모양으로 쓰고, 새 `ALIGN_LEFT`·`ALIGN_RIGHT`·`ALIGN_CENTER(value, width)`는 한글을 2칸으로 세는 화면 칸 너비까지 공백을 채운다. 0.39.0(스펙 v0.30.0)은 `ROUND`·`FLOOR`·`CEIL(n, [digits])`가 남길 소수 자릿수를 받고 새 `TRUNC`가 0 쪽으로 자른다 — 이진값이 아니라 `PRINT`가 보여 주는 최단 자릿수를 반올림하므로 `FLOOR(0.29, 2)`는 `0.29`다 — `ROUND`의 동점은 0에서 먼 쪽(`ROUND(-2.5)` → `-3`)이다. 새 `FORMAT(format, values...)`는 `{}`·`{:spec}` 자리 표시(정렬·폭·`0`·`,`·`.Nf`, 0.40.0에서 숫자 모양으로 바뀜)로 문자열을 만들고, `PRINTF`는 그것을 한 줄로 출력한다. 0.38.0(스펙 v0.29.0)의 `REGEX_FIND`는 `[전체매치, 그룹1, …]` 배열 대신 매치 객체 `{match, position, groups, named}`를 돌려준다 — `groups.N`이 그룹 N이고, `position`은 1부터 세는 위치, `named`는 이름 붙은 그룹을 패턴 순서대로 담는다 — 그리고 새 `REGEX_FIND_ALL`이 모든 매치를 왼쪽부터 겹치지 않게 같은 객체의 배열로 돌려준다. 0.37.0(스펙 v0.28.0)의 `LIST_DIR_NAMES(path, [pattern])`는 이름만이 아니라 `{name, type}`을 돌려준다 — 링크는 따라가지 않고 `"link"`, 디렉터리는 `"dir"`, 그 밖은 `"file"` — 항목마다 lstat 한 번뿐이라 링크가 많은 큰 디렉터리에서도 `LIST_DIR`보다 훨씬 빠르다. 0.36.0(스펙 v0.27.0)의 `LIST_DIR` 변경 — 따라갈 수 없는 링크(대상 없음·접근 불가·순환)는 호출 전체를 실패시키지 않고 type `"link"`, size 0으로 나열되고, 선택 인자 `pattern`(`*`, `?`, `[...]`, `[!...]`, `{a,b}` glob)으로 이름을 거르며, 파일 I/O 에러 메시지는 이유를 앞에 붙인다(`No such file or directory: ./x`) — 은 그대로이고, TeeBox가 쓰는 v1 provider도 같은 코드로 나열한다. 0.35.0의 `FILE_LINES`, 0.34.0의 REPL `:load`와 `--result-only`, 0.30.0의 depth 1 `import`는 그대로다. Java 7/8 구현체는 갱신하지 않는다.

## 빌드 / 테스트

JDK 25 toolchain이 필요하다(`~/.gradle/gradle.properties`의 `org.gradle.java.installations.paths`에 JDK 25 home 등록). 두 모듈로 구성된다: **`propertee-core`**(엔진 — TeeBox가 의존), **`propertee-cli`**(`propertee2` 커맨드).

```bash
./gradlew build     # 두 모듈 컴파일 + 전체 테스트(conformance 137 fixture 포함)
```

## 실행 (CLI)

```bash
./gradlew dist                                  # → dist/propertee2-0.60.0.jar + dist/propertee2.jar(안정 경로 사본)
java -jar dist/propertee2-0.60.0.jar script.tee

# 호스트 프로퍼티 주입(-p, JSON object → 빌트인 프로퍼티 / _PROPS)
java -jar dist/propertee2-0.60.0.jar -p '{"width":100,"height":200}' script.tee

# 스크립트 파일 없이 실행하면 인터랙티브 REPL (0.18.0)
java -jar dist/propertee2-0.60.0.jar

# 결과값만 JSON으로 출력 (0.34.0) — PRINT 출력은 버리고 stderr는 그대로
java -jar dist/propertee2-0.60.0.jar --result-only script.tee

# 평소처럼 실행하고, 끝나면 결과값을 JSON 한 줄로 덧붙여 출력 (0.55.0)
java -jar dist/propertee2-0.60.0.jar --show-result script.tee

# SHELL 명령의 출력을 실행 중에 화면(stderr)에 표시 (0.48.0)
java -jar dist/propertee2-0.60.0.jar --show-shell script.tee

# 실행하지 않고 검사: 구문, 로드 시점 규칙, import (0.54.0)
java -jar dist/propertee2-0.60.0.jar --check script.tee
```

**`--result-only`:** 스크립트의 결과값을 JSON 한 줄로 stdout에 찍는다. 결과값은 TeeBox가 run 결과로 돌려주는 값과 같다: 최상위 `return` 값, 없으면 마지막 전역 변수 `result`, 둘 다 없으면 `{}`. `PRINT` 출력은 버리고, stderr로 가는 진단(`[THREAD ERROR]` 등)은 그대로 둔다. 런타임 에러는 `Runtime error:` 줄을 stderr에 쓰고 종료 코드 1로 끝나며, `onerror` 핸들러가 실행됐으면 그 핸들러가 `return`한 값이 결과다(0.46.0; 0.52.0부터 한 단어). 기본 모드는 에러 줄을 전처럼 stdout에 쓰고, 0.46.0부터 종료 코드 1로 끝난다(전에는 0). 결과에 JSON으로 쓸 수 없는 `Infinity`·`-Infinity`·`NaN`이 있어도 같다: `propertee2: the result contains NaN at result.list.2, which JSON cannot represent`를 stderr에 쓰고 종료 코드 1(0.41.0). 옵션은 스크립트 경로 앞에 둔다(뒤는 `_ARGS`). `-i`와는 함께 쓸 수 없다. 임베딩 호스트는 같은 값을 `Engine.execute(...)`가 돌려주는 `Engine.Outcome#result()`로 얻는다.

**`--show-result` (0.55.0):** 스크립트를 평소처럼 실행하고, 끝나면 `--result-only`가 찍는 결과값 줄을 stdout의 마지막 줄로 덧붙인다. `PRINT` 출력, `Runtime error:` 줄, 종료 코드는 옵션이 없을 때와 같다. 런타임 에러로 끝난 실행에는 결과값이 없어 아무것도 덧붙이지 않고, `onerror` 핸들러가 실행됐으면 그 핸들러가 `return`한 값을 덧붙인다. `--show-shell`과는 함께 쓸 수 있고, `--result-only`·`--check`와는 함께 쓸 수 없다(사용법 에러, 종료 코드 2). 0.58.0부터 `-i`·REPL·`--dap`에서도 동작한다: 세션이 실행하는 스크립트(`-i`의 스크립트, `:run`, `:debug`, DAP 클라이언트가 띄운 스크립트)가 끝날 때마다 같은 결과값 줄이 나온다. REPL에서는 그 줄이 스크립트의 에코를 대신하고, 직접 입력한 식은 전처럼 에코된다.

**SHELL:** CLI(스크립트 모드·REPL 모두)는 in-process `SimpleTaskRunner`(`/bin/sh -c`, Linux/macOS; 스트림당 최신 1 MiB rolling cap)를 기본 배선하므로 `SHELL("...")`이 호스트 설정 없이 바로 동작한다. 제한을 넘으면 오래된 출력은 누락될 수 있고 최신 suffix가 Result에 남는다. 전체 대용량 출력이 필요하면 파일로 명시적으로 redirect한다. 임베딩 기본값은 여전히 `UnsupportedTaskRunner`(`SHELL() requires a host-provided TaskRunner ...`) — 필요하면 `new Engine().setTaskRunner(new SimpleTaskRunner())`.

**`--show-shell` (0.48.0):** `SHELL` 명령이 쓰는 출력(stdout과 stderr)을 명령이 실행되는 동안 stderr에 보여 준다. 옵션이 없으면 명령의 출력은 `SHELL()`이 돌려주는 Result에만 담기므로, 스크립트가 `PRINT`하기 전에는 — 곧 명령이 끝나기 전에는 — 화면에 나오지 않는다.
- `SHELL()`이 돌려주는 값과 stdout은 옵션이 있든 없든 같다. `> out.txt`나 `--result-only`와 함께 써도 stdout에는 섞이지 않는다. 스크립트가 그 값을 `PRINT`하면 터미널에는 두 번 보인다.
- 줄 단위로 나온다. `multi`에서 함께 실행 중인 명령들의 줄은 서로 섞이지 않고 온전한 줄로 이어지며, 어느 명령의 줄인지는 표시하지 않는다. 줄바꿈 없이 끝난 마지막 줄에는 줄바꿈이 붙고, 64 KiB를 넘는 줄은 나뉘어 나온다.
- 명령의 출력은 터미널이 아니라 파이프로 연결된다. 그래서 출력을 모아서 쓰는 프로그램은 줄이 늦게, 한꺼번에 나온다 — 예를 들어 `python3`은 `-u`를 주어야 줄마다 나온다.
- 스크립트 모드와 REPL에서 동작하고, 0.58.0부터 `--dap`에서도 동작한다(`propertee2 --show-shell --dap`): 명령의 출력이 실행되는 동안 category `stderr`의 `output` 이벤트로 나가 IDE의 디버그 콘솔에 보인다. 옵션은 스크립트 경로 앞에 둔다(뒤는 `_ARGS`). `--dap`에서는 `--show-shell`·`--show-result`를 launch 요청이 아니라 명령줄에서 읽으므로, VS Code 확장에서는 `propertee.runtime.args`에 넣으면 Run과 Debug에 함께 적용된다.
- TeeBox는 task의 출력을 따로 기록해 run 화면과 API로 보여 주므로 이 옵션과 무관하다. 임베딩 호스트는 `new SimpleTaskRunner(stream)`으로 같은 동작을 얻는다.

**`--check` (0.54.0):** 스크립트를 실행하지 않고 검사한다. 실행이 첫 문장 전에 하는 일 — 스크립트를 읽고, 파싱하고, 로드 시점 규칙을 적용하고, import를 찾아 파싱하고 검사하기 — 까지만 하고 멈춘다.
- 실행될 스크립트라면 아무것도 찍지 않고 종료 코드 0이다. 아니면 실행이 멈췄을 에러를 실행과 같은 문구(`propertee2: <file>: syntax error at …`, `Runtime error: Runtime Error at line L:C: …`)로 stderr에 쓰고 종료 코드 1이며, stdout은 비어 있다. 읽을 수 없는 스크립트나 모듈 루트도 실행과 같이 알린다.
- 실행해야만 드러나는 에러(없는 함수, 타입 에러, 스크립트 자신의 대문자 함수 이름)는 알리지 않는다.
- import는 실행과 같은 곳(`--module-root`, 없으면 스크립트의 디렉터리)에서 찾는다. `-p`는 전처럼 JSON 객체인지 검사한다. `-i`·`--result-only`와는 함께 쓸 수 없다(사용법 에러, 종료 코드 2).
- 임베딩 호스트는 `Engine.check(source)`로 같은 검사를 한다: 실행이 시작될 스크립트면 그냥 돌아오고, 아니면 그 실행이 거부될 예외(`Parsing.SyntaxException` 또는 `TeeError`)를 던진다. Rust 런타임(propertee2-rust 0.6.0)의 `--check`·`Engine::check`와 같은 동작이다.

> 런타임에 **JDK 25**가 필요하다. 개발 중에는 `./gradlew :propertee-cli:run --args="script.tee"`도 가능.

**REPL(0.18.0):** 전역 변수·사용자 함수가 입력 사이에 유지되고, 각 입력은 스크립트와 완전히 동일한 의미론으로 실행된다(`SLEEP`/`multi`/`thread` 포함). 블록(`if`/`loop`/`function` … `end`)이 닫히지 않으면 다음 줄로 계속 입력(`...>` 프롬프트; 빈 줄로 취소), 마지막 맨 표현식의 값은 JSON으로 에코된다(`{}`는 에코 안 함) — 0.58.0부터이고, 전에는 PRINT 표시형이어서 `a = {"test": "hello"}`의 `a`가 `{ "test": 'hello' }`로 나왔다. 이제 `{"test":"hello"}`이고 문자열은 `"hello"`다. `debug>` 프롬프트의 에코, `:vars`·`:globals`, `f returned …`, DAP의 evaluate 결과와 변수 값도 같다. `PRINT`의 출력은 바뀌지 않았다. 런타임 에러는 스크립트 모드와 같은 `Runtime error:` 한 줄을 찍고 세션은 계속된다. `:help`/`:exit`. 스크립트 파일은 `:load <file>`로 불러오고(실행하지 않음, 0.34.0) `:run`으로 실행, `:debug`로 첫 문장에서 멈춘 채 실행, `:list`로 줄 번호와 함께 본다. 줄 브레이크포인트는 `:b <line>`. 디버거가 멈춘 `debug>` 프롬프트에서는(0.49.0) `:list`(`:l`)가 멈춘 줄과 그 앞뒤 다섯 줄을, `:list all`이 소스 전체를 보여 준다(멈춘 줄은 `>`, 브레이크포인트 줄은 `*`). 파이프 입력도 동작한다(`echo 'FIND("abcd","c")' | propertee2` → `[3]`). 임베딩은 `Engine.session(props, out, err)` → `Session.eval(snippet)`(에코 값 반환, 없으면 Java null).

## 임베드 (Java 호스트)

```java
import com.flatide.propertee2.interp.Engine;

String out = new Engine()
        .registerExternal("GET_BALANCE", args -> lookupBalance((String) args.get(0))) // 값→Result.ok, throw→Result.error
        .registerExternalAsync("DB_QUERY", args -> db.query((String) args.get(0)))    // blocking I/O는 Coop.blocking 경유
        .setIgnoredFunctions(java.util.Set.of("SHELL"))                                 // 특정 함수 비활성화
        .run(source, java.util.Map.of("width", 100));                                  // -p 프로퍼티
// out == 스크립트 stdout(런타임 에러도 "Runtime error: ..." 한 줄로 포함)
```

호스트 통합: built-in 프로퍼티(`-p`/`_PROPS`), `ENV`·파일 I/O(`DefaultPlatformProvider`), 외부 함수 등록(기본 `registerExternal`/`registerExternalAsync`은 **baton 반납=`Coop.blocking` 경유**, non-blocking 보장 시 `registerPure`), 키워드/함수 숨김(`setHiddenKeywords`/`setIgnoredFunctions`). 외부 함수 인자·반환은 deep-copy로 격리된다.

**run 중단(0.16.0):** v1-API façade로 실행하는 호스트(TeeBox처럼 `ProperTeeInterpreter`+`scheduler.Scheduler` 사용)는 다른 스레드에서 `visitor.abort()`(또는 `scheduler.abort()`)를 호출해 실행 중인 run을 협조적으로 끝낼 수 있다 — 문장 경계·루프 반복·SLEEP(즉시 기상)·blocking 호출 반환 시점에서 적용되고, 중단된 `execute`는 스크립트 에러(`ProperTeeError`)와 구별되는 `ProperTeeAborted`를 던진다. 같은 체크포인트가 1024회마다 `Thread.yield()`로 캐리어를 양보해, CPU-bound 스크립트가 같은 JVM의 다른 run들을 굶기지 못한다(`-Dpropertee2.coop.slice=N`으로 조정).

## 동작 모델 (요약)

- ProperTee 논리 스레드 1개 = **Java virtual thread 1개**. **단일 바톤**으로 "한 번에 하나만" 실행 → purity·무락·결정론 보존. 콜스택 자체가 continuation이라 표현식 한복판에서도 협력 중단.
- 모든 잠재적 blocking(`SLEEP`/host I/O/외부 함수)은 `Coop.blocking`으로 **"바톤 반납→blocking→재획득"** → cooperative scheduler를 멈추지 않음.
- `multi`는 워커별 vthread + 결정론적 round-robin(문장 경계 인터리빙) + 라이브 monitor + 워커 purity(globals read-only 스냅샷).

## 두 라인의 관계

| | `propertee-java` v1.0.0 | `propertee2-java` (이 repo) |
|---|---|---|
| JDK | Java 7/8 | Java 25 LTS |
| 실행 모델 | stepper + scheduler | vthread 코루틴 + 단일 바톤 |
| 소비처 | 레거시 expression-evaluator 서버 | TeeBox |
| 정책 | 유지보수(스펙 동기화+보안/버그픽스, 런타임 기능 없음) | 활성 개발 |

## 문서

- [`docs/java25-vthread-runtime-design-ko.md`](docs/java25-vthread-runtime-design-ko.md) — 설계도 정본(모델/Coop 계약/단계 PA–PF)
- [`docs/value-model-and-builtins.md`](docs/value-model-and-builtins.md) — 값-수준 의미 계약
- [ProperTee `LANGUAGE.md`](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md) — 언어 명세(이 저장소는 그 사본을 두지 않는다)
- [`docs/runtime-notes.md`](docs/runtime-notes.md) — 이 런타임이 명세를 구현하는 방식: 명세의 절마다 붙는 런타임 주석, Java 호스트 예시, 스펙 버전별 릴리스
- [`docs/conformance-tests.md`](docs/conformance-tests.md) — conformance 목록
- [`docs/spike-findings.md`](docs/spike-findings.md) — 협력 모델 검증 spike 결과
- [`CHANGELOG.md`](CHANGELOG.md)
