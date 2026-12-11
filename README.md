# GeckoViewTV

Android TV 리모컨으로 웹을 탐색하는 GeckoView 브라우저입니다.

## 사용법

- 상단 탭 표시줄에서 새 탭을 열거나 현재 탭을 닫을 수 있습니다. 주소창에는 입력 내용과 맞는 열린 탭, 즐겨찾기, 최근 방문 페이지가 표시됩니다.
- 도구 모음에서 아래로 누르면 웹페이지로 이동합니다. 웹페이지에서는 방향키로 커서를 움직이고 확인으로 누릅니다. 화면 가장자리와 채널 ▲/▼ 버튼으로 스크롤할 수 있습니다. 뒤로 버튼을 누르면 도구 모음으로 돌아옵니다.
- 방향키를 처리하는 웹사이트에서는 **메뉴 → 페이지 도구 → 웹 키 입력으로 전환**을 사용하세요. **메뉴 → 페이지 도구 → 전체 화면**으로 도구 모음을 숨길 수 있습니다.
- **설정 → 화면 및 리모컨**에서 웹페이지 글자를 키우거나 화면 가장자리가 잘리는 TV에 여백을 추가할 수 있습니다. 페이지별로 데스크톱 화면과 모바일 화면을 전환할 수 있습니다.
- **탭**에서 최대 8개 탭을 관리하고, 비공개 탭을 열거나 최근에 닫은 탭을 다시 열 수 있습니다. **메뉴**에서 사이트 정보, 페이지에서 찾기, 즐겨찾기, 방문 기록과 다운로드를 열 수 있습니다.
- 저장한 APK는 **다운로드 → 설치 요청**을 선택하고 Android 설치 화면에서 승인하세요. uBlock Origin Lite는 기본으로 켜져 있으며 **설정 → 개인정보**에서 관리할 수 있습니다.
- 키보드에서는 Ctrl+L로 주소 입력, Ctrl+T로 새 탭, Ctrl+Shift+T로 닫은 탭 복원, Ctrl+Tab으로 탭 전환, Ctrl+W로 닫기, Ctrl+F로 페이지에서 찾기, F5로 새로고침, F6으로 도구 모음 전환, F11로 전체 화면을 실행할 수 있습니다.

## APK 다운로드

지니TV MA4000에서는 Downloader 앱에 **2470846**을 입력하면 최신 ARM32 APK를 받을 수 있습니다.

Android 8.0 이상을 지원합니다.

| 기기 ABI | 최신 APK |
| --- | --- |
| armeabi-v7a (지니TV MA4000) | [다운로드](https://github.com/JavaJoaKR/GeckoViewTV/releases/latest/download/GeckoViewTV-armeabi-v7a.apk) |
| arm64-v8a | [다운로드](https://github.com/JavaJoaKR/GeckoViewTV/releases/latest/download/GeckoViewTV-arm64-v8a.apk) |
| x86_64 (에뮬레이터 및 일부 기기) | [다운로드](https://github.com/JavaJoaKR/GeckoViewTV/releases/latest/download/GeckoViewTV-x86_64.apk) |

앱을 열면 서명된 릴리스를 확인하고, 새 버전이 있으면 APK를 자동으로 내려받습니다. 메뉴에서 **업데이트 설치**를 선택하고 Android 설치 화면에서 승인하세요. 메뉴의 **업데이트 확인**으로 즉시 다시 확인할 수 있습니다.

정식 배포 키 설정 전에는 다운로드 링크에서 프리뷰 APK를 제공합니다. 프리뷰 APK 간 덮어쓰기 업데이트는 지원되지 않습니다.

## 개발

JDK 21, Gradle 9.9.2, Android SDK 37.1, Bash, curl, Python 3을 사용합니다.

```sh
gradle --build-cache :app:assembleDebug :app:lintDebug
```

앱은 Android 네이티브 UI와 GeckoView를 사용합니다. GeckoView 엔진은 ABI당 하나만 패키징합니다. 기본 APK는 다운로드 크기를 줄이기 위해 네이티브 라이브러리를 압축합니다. 설치 시에는 Android가 라이브러리를 풀 공간이 추가로 필요합니다. APK에서 라이브러리를 직접 읽는 빌드는 Gradle에 `-PdirectNativeLibraries`를 지정해 만들 수 있습니다. 빈 시작 화면에서 Gecko 런타임 초기화는 첫 웹페이지를 열 때 시작합니다. 열지 않은 복원 탭에는 GeckoSession을 만들지 않습니다. 대기 중인 탭은 비활성화하고, Android가 메모리 부족을 알리면 상태가 저장된 일반 탭의 세션을 종료한 뒤 해당 탭을 선택할 때 복원합니다. 커서 애니메이션은 입력을 멈춘 뒤 잠시 재생됩니다.

[TV Bro](https://github.com/truefedex/tv-bro)의 방향키 커서와 화면 가장자리 스크롤, [AxTVBrowser](https://github.com/polite0803/AxTVBrowser)의 활성 탭 수명 주기, [Luna Browser](https://github.com/newhalo/luna-browser)의 본문과 도구 모음 분리를 참고했습니다. 앱의 UI와 리모컨 처리는 이 저장소에서 새로 구현했습니다. 주소 추천과 탭 관리는 [Firefox](https://support.mozilla.org/en-US/kb/address-bar-autocomplete-firefox)와 [Chrome](https://support.google.com/chrome/answer/2391819)의 사용 흐름을 참고했습니다. 리모컨 입력 모드 전환과 탐색 도구 배치는 [Rhenium](https://github.com/smolcars/rhenium)과 [Saruki](https://github.com/SarukiBrowser/saruki)를 참고했습니다.

무채색 화면의 정보 구조와 검증에는 [Design Engineering](https://github.com/ByeonDoHyeon06/design-engineering), [Impeccable](https://github.com/pbakaus/impeccable)의 Android, 대비, 모션 및 레이아웃 가이드, [Frontend Design](https://github.com/anthropics/skills/tree/main/skills/frontend-design), [Web Design Guidelines](https://github.com/vercel-labs/agent-skills/tree/main/skills/web-design-guidelines)를 참고했습니다.

GeckoView 소스와 라이선스는 [Mozilla Firefox 소스](https://github.com/mozilla-firefox/firefox)에서 확인할 수 있습니다. 기본 확장은 Raymond Hill의 [uBlock Origin Lite 2026.1204.2038](https://github.com/uBlockOrigin/uBOL-home/tree/2026.1204.2038) Firefox 배포본을 해시 검증 후 번들에 포함합니다. 확장 라이선스는 GPL-3.0입니다.

### 배포 서명

GitHub Actions 리포지토리 시크릿에 기존 배포 키가 있다면 그 키를 계속 사용합니다. 첫 배포라면 별도의 PKCS#12 키를 생성하고 아래 두 시크릿을 등록하세요.

- `GECKO_SIGNING_KEY` — `geckoviewtv` 별칭을 가진 PKCS#12 파일의 Base64 텍스트
- `GECKO_SIGNING_PASSWORD` — 해당 저장소의 비밀번호. 키와 저장소의 비밀번호는 같아야 합니다.

키가 없다면 JDK의 `keytool`로 생성할 수 있습니다. 키 파일과 비밀번호는 Git에 커밋하지 않습니다.

```sh
umask 077
keytool -genkeypair -storetype PKCS12 -keystore geckoviewtv.p12 \
  -alias geckoviewtv -keyalg RSA -keysize 4096 -validity 10000
```

등록한 다음 `main`의 Android build 워크플로를 실행하면 서명된 APK가 게시됩니다. 워크플로는 이전 정식 릴리스의 인증서 지문과 새 파일의 인증서 지문을 비교합니다. 프리뷰에서 첫 정식 릴리스로 전환할 때는 앱 서명이 달라 재설치가 필요합니다.
