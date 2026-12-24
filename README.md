# 📺 OnAir

## Requirement
 - JDK 25

## 📃 Skript
```scss
on streaming chat:
    broadcast "채팅: %platform of chat% - %chat user's id%: %content of the chat%"

on streaming donate:
    broadcast "후원: %platform of donate% - %donate user's id%: %content of donate message% (%donate amount%원)"

on streaming connection:
    broadcast "%player% 님이 %platform of connection% 계정을 연동했습니다!"

on streaming disconnection:
    broadcast "%player% 님이 %platform of disconnection% 계정 연동을 해제했습니다!"
```

## ⛓️ PlaceholderAPI
### 기본 정보
- `%onair_connection%` - 연동된 플랫폼 목록
- `%onair_check_connection_<id>%` - 특정 연동 상태 확인
  - `<id>`: CHZZK, YOUTUBE, TOONATION, TWITCH, SOOP
- `%onair_<id>_(display|id)%` - 플레이어 연동 채널 확인
## 🦀 Native library

`onair-api` 의 네트워크 처리는 Rust(`onair-api/native`)로 구현되어 있고, FassionFruit(FFM)로 로드합니다.

- 빌드: JDK 25, Rust(cargo)
- 실행: JDK 25. 서버 실행 옵션에 `--enable-native-access=ALL-UNNAMED` 를 추가하세요.
- `./gradlew build` 는 빌드한 머신의 플랫폼용 라이브러리만 JAR에 넣습니다.
- 다른 플랫폼의 라이브러리는 `onair-api/natives/<os>-<arch>/` 에 넣으면 함께 패키징됩니다.
  - `linux-x86_64`, `linux-aarch64`: `libonair_native.so`
  - `windows-x86_64`: `onair_native.dll`
  - `macos-x86_64`, `macos-aarch64`: `libonair_native.dylib`
- Linux 라이브러리는 빌드한 머신의 glibc 버전 이상에서만 로드됩니다.

## Toonation

채널 이름 조회에는 서버에 Google Chrome 또는 Chromium 이 필요합니다.

- 실행 파일을 찾지 못하면 환경 변수 `CHROME_PATH` 에 전체 경로를 지정하세요.
- root 계정에서는 Chrome 샌드박스 제한으로 실패할 수 있으므로 일반 계정으로 서버를 실행하세요.

## 🛠️ Tech Stack

| name |  content  |  url  |
|---|---|---|
| streaming-rs | native code  | https://github.com/mrjimin/streaming-rs  |
| chzzkbridge|  onair mods | https://github.com/mrjimin/chzzkbridge|
 | Canvas | onair setting ui | https://github.com/Chubbyduck1/Canvas|

