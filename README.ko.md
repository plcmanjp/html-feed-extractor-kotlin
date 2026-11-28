# HTML Feed Extractor for Kotlin

[English documentation](README.md)

정적 HTML에서 게시물처럼 반복되는 목록을 찾고, 제목과 링크를 추출할 CSS 선택자를 제안하는 Kotlin/JVM 라이브러리입니다.

- `RepeatedBlockScanner`는 반복 목록 후보와 미리보기를 반환합니다.
- `TextNodeSearch`는 문구가 포함된 노드의 경로를 찾습니다. 그 경로를 `SelectorCandidateBuilder`에 전달하면 CSS 선택자 후보와 매칭 수를 얻을 수 있습니다.
- `FieldSuggestionBuilder`는 목록에 사용할 제목, 링크, 이미지, 요약, 작성자와 날짜 선택자를 제안합니다.
- `HtmlDomParser`는 선택한 프로파일로 항목을 추출하고, 항목을 건너뛴 이유를 진단 정보로 제공합니다.

`io.github.plcmanjp.htmlfeed` 패키지를 사용했다면 import 경로를 `htmlfeed`로 바꾸세요.

## 사용 예

기준 URL은 HTML에 포함된 상대 링크를 해석하는 데 사용합니다.

```kotlin
import htmlfeed.HtmlDomParser
import htmlfeed.ParseResult
import htmlfeed.RepeatedBlockScanner
import java.nio.file.Files
import java.nio.file.Path

val html = Files.readString(Path.of("src/test/resources/html/lab-updates.html"))
val base = "https://lab.example/updates/"
val scan = RepeatedBlockScanner.scan(html, base)
val candidate = when (scan) {
    is RepeatedBlockScanner.Outcome.Success -> scan.candidates.firstOrNull()
    is RepeatedBlockScanner.Outcome.Failure -> error(scan.reason)
} ?: error("No repeated list found")

val profile = candidate.suggestedMapping.toDomSelectorProfile(candidate.itemSelector)
when (val result = HtmlDomParser.parse(html, base, profile)) {
    is ParseResult.Success -> result.entries.forEach { println(it.title + " " + it.link) }
    is ParseResult.Failure -> error(result.reason)
}
```

## 빌드와 테스트

JDK 17로 Gradle Wrapper를 실행합니다.

```powershell
.\gradlew.bat build
```

macOS와 Linux에서는 `./gradlew build`를 실행합니다. 산출물을 처음부터 검증할 때는 새 체크아웃에서 `clean build`를 실행합니다. 테스트 예제는 모두 합성 HTML입니다.

## 입력 범위

입력은 호출자가 전달한 HTML 문자열과 선택적 기준 URL입니다. JavaScript 렌더링이나 HTTP 수집은 호출자 영역입니다. CSS 선택자는 호출자가 제어하는 설정을 사용합니다. 추출한 텍스트와 URL을 외부에 표시하거나 요청에 사용하기 전에 대상 환경의 정책을 적용해야 합니다.

## 출처와 라이선스

FeedGrove의 HTML 분석과 추출 코드를 기반으로 했습니다. 라이선스는 [Apache-2.0](LICENSE)입니다. [외부 의존성 고지](THIRD_PARTY_NOTICES.ko.md)를 참고하세요.
