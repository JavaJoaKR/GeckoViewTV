# GeckoViewTV

Android TV 리모컨으로 웹을 탐색하는 GeckoView 브라우저입니다.

## 사용법

- 홈에서 **주소 또는 검색어**를 선택하세요. 최근에 방문한 페이지와 즐겨찾기를 홈에서 바로 열 수 있습니다.
- 웹페이지에서는 방향키로 커서를 움직이고 확인 버튼으로 누릅니다. 커서가 화면 가장자리에 닿으면 그 방향으로 스크롤합니다.
- 뒤로 버튼으로 주소창과 도구 모음을 엽니다. **페이지**를 선택하거나 도구 모음에서 아래로 이동하면 본문으로 돌아갑니다.
- **탭**에서 최대 8개 탭을 관리합니다. **메뉴**에서 데스크톱 사이트 모드, 방문 기록, 콘텐츠 차단을 설정합니다.
- uBlock Origin Lite는 기본 활성화되며 초기화에 실패하면 메뉴에서 다시 시도할 수 있습니다.

## APK

[GitHub Actions](https://github.com/JavaJoaKR/GeckoViewTV/actions/workflows/android.yml)의 성공한 실행에서 기기 ABI와 이름이 같은 산출물을 받으세요. Android 8.0 이상이 필요합니다.

| 기기 ABI | APK |
| --- | --- |
| armeabi-v7a · 지니TV MA4000 | app-armeabi-v7a-debug.apk |
| arm64-v8a | app-arm64-v8a-debug.apk |
| x86_64 · 에뮬레이터 및 일부 기기 | app-x86_64-debug.apk |

프리뷰 APK는 CI 검증용입니다. 기기별 설치와 DRM 동영상 재생 여부는 별도 확인이 필요합니다.

## 개발

JDK 21, Gradle 9.9.2, Android SDK 37.1, Bash, curl, Python 3을 사용합니다.

```sh
gradle --build-cache :app:assembleDebug :app:lintDebug
```

앱은 Android 네이티브 UI와 GeckoView를 사용합니다. GeckoView 엔진은 ABI당 하나만 패키징합니다. 기본 APK는 다운로드 크기를 줄이기 위해 네이티브 라이브러리를 압축합니다. 설치 시에는 Android가 라이브러리를 풀 공간이 추가로 필요합니다. APK에서 라이브러리를 직접 읽는 빌드는 Gradle에 `-PdirectNativeLibraries`를 지정해 만들 수 있습니다. 열지 않은 복원 탭에는 GeckoSession을 만들지 않습니다. 대기 중인 탭은 비활성화합니다.

[TV Bro](https://github.com/truefedex/tv-bro)의 방향키 커서와 화면 가장자리 스크롤, [AxTVBrowser](https://github.com/polite0803/AxTVBrowser)의 활성 탭 수명 주기, [Luna Browser](https://github.com/newhalo/luna-browser)의 본문과 도구 모음 분리를 참고했습니다. 앱의 UI와 리모컨 처리는 이 저장소에서 새로 구현했습니다. 주소 검색과 홈 구성은 Firefox의 사용 흐름을 참고했습니다.

GeckoView 소스와 라이선스는 [Mozilla Firefox 소스](https://github.com/mozilla-firefox/firefox)에서 확인할 수 있습니다. 기본 확장은 Raymond Hill의 [uBlock Origin Lite 2026.1204.2038](https://github.com/uBlockOrigin/uBOL-home/tree/2026.1204.2038) Firefox 배포본을 해시 검증 후 번들에 포함합니다. 확장 라이선스는 GPL-3.0입니다.
