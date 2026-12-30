<p align="center">
  <img src="assets/icon_512.png" alt="AdGuard Tube Icon" width="128" />
</p>

<h1 align="center">AdGuard Tube</h1>

<p align="center">
  YouTube 앱 UX 그대로 탐색하고, 동영상을 누르면 즉시 <strong>AdGuard 플레이어</strong>로 광고 없이 재생하는 Android 앱
</p>

---

## 주요 기능

- **실제 YouTube 모바일 UX 그대로 사용**: Google 계정 로그인, 구독 목록, 알고리즘 추천 피드, 검색, 재생목록, 다크/라이트 테마를 그대로 사용할 수 있습니다.
- **원탭 AdGuard 플레이어 직접 실행**: 동영상을 탭하는 즉시 공유 시트 팝업 없이 설치된 AdGuard(`com.adguard.android` / `com.adguard.android.contentblocker`)의 YouTube 플레이어 액티비티로 바로 전환됩니다.
- **멀티 레이어 SPA 가로채기**:
  - 캡처 단계 클릭 인터셉트 → 피드 스크롤 위치를 잃지 않고 바로 AdGuard 플레이어로 전환
  - `history.pushState` / `replaceState` 훅 + `WebViewClient` 네이티브 2중 안전망
- **Shorts 지원**: Shorts도 AdGuard 플레이어로 자동 실행하며, 호환성을 위해 `/watch?v=` 표준 URL로 변환하는 옵션을 제공합니다.
- **빠른 설정(방패 버튼)**:
  - 우측 하단 방패 버튼 탭: 현재 앱 버전 확인, **업데이트 확인 → 다운로드 → 바로 설치**(GitHub Releases 연동), AdGuard 연결 상태 확인, 자동 실행 ON/OFF, Shorts 설정, 마지막 영상 다시 열기
  - 방패 버튼 길게 누르기: AdGuard 자동 실행 즉시 토글 (댓글 확인 등 잠깐 웹 내 재생이 필요할 때 유용)
- **고정 릴리즈 서명 키**: GitHub Actions 릴리즈 빌드에 고정 키스토어 서명을 적용해 이후 업데이트 시 기존 앱 위에 그대로 덮어쓰기 설치가 가능합니다.
- **외부 YouTube 링크 공유/열기 지원**: 다른 앱에서 YouTube 링크를 `AdGuard Tube`로 공유하면 바로 AdGuard 플레이어로 전달합니다.
- **AdGuard 녹색 YouTube 아이콘**: YouTube 아이콘의 빨간색을 AdGuard 공식 브랜드 녹색(`#68BC71`)으로 변경한 Adaptive Icon 및 Android 13+ Monochrome 아이콘을 적용했습니다.

## 사전 요구 사항

- Android 7.0 (API 24) 이상
- 기기에 [AdGuard for Android](https://adguard.com/adguard-android/overview.html) 또는 **AdGuard Mini**가 설치되어 있어야 합니다.

## 빌드 방법

```bash
# 단위 테스트 실행
./gradlew testDebugUnitTest

# Debug APK 빌드
./gradlew assembleDebug

# Release APK 빌드 (사이드로딩용 서명 포함)
./gradlew assembleRelease
```

빌드된 APK 위치:
- Release: `app/build/outputs/apk/release/app-release.apk`
- Debug: `app/build/outputs/apk/debug/app-debug.apk`
