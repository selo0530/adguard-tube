<p align="center">
  <img src="assets/icon_512.png" alt="AdGuardTube Icon" width="128" />
</p>

<h1 align="center">AdGuardTube</h1>

<p align="center">
  YouTube 앱 UX 그대로 탐색하고, 동영상을 누르면 즉시 <strong>AdGuard 플레이어</strong>로 광고 없이 재생하는 Android 앱
</p>

---

## 주요 기능

- **실제 YouTube 모바일 UX 그대로 사용**: Google 계정 로그인, 구독 목록, 알고리즘 추천 피드, 검색, 재생목록, 전체화면 재생, 다크/라이트 테마를 그대로 사용할 수 있습니다.
- **3가지 재생 모드 지원 (방패 버튼에서 즉시 전환)**:
  1. **인앱 광고 차단 재생 + 댓글 (원본 UX)**: `network_security_config` 사용자 CA 신뢰(AdGuard HTTPS 필터링 연동) + 네이티브 광고 URL 차단 + YouTube 광고 페이로드/배너 제거로 **영상 재생과 댓글을 한 화면에서** 함께 이용합니다.
  2. **AdGuard 플레이어 + 댓글 대기 (PiP 연동)**: 외부 AdGuard 플레이어를 실행하면서 뒤편 화면에 해당 영상의 무음 댓글 화면을 미리 열어 두어, 플레이어를 PiP로 줄이면 바로 댓글을 볼 수 있습니다.
  3. **AdGuard 플레이어 전용 (피드 유지)**: 피드 스크롤 위치를 유지한 채 바로 AdGuard 플레이어로 전환합니다.
- **Shorts 지원**: 외부 AdGuard 모드에서 Shorts도 자동 실행하며, 호환성을 위해 `/watch?v=` 표준 URL로 변환하는 옵션을 제공합니다.
- **빠른 설정(방패 버튼)**:
  - 우측 하단 방패 버튼 탭: 재생 모드 전환, 현재 영상 AdGuard 플레이어로 열기, 현재 앱 버전 확인, **업데이트 확인 → 다운로드 → 바로 설치**(GitHub Releases 연동), AdGuard 연결 상태 확인
  - 방패 버튼 길게 누르기: 3가지 재생 모드를 빠르게 순환 전환
- **고정 릴리즈 서명 키**: GitHub Actions 릴리즈 빌드에 고정 키스토어 서명을 적용해 이후 업데이트 시 기존 앱 위에 그대로 덮어쓰기 설치가 가능합니다.
- **외부 YouTube 링크 공유/열기 지원**: 다른 앱에서 YouTube 링크를 `AdGuardTube`로 공유하면 바로 AdGuard 플레이어로 전달합니다.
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
