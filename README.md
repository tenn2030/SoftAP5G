# SoftAP 5G

OPPOスマホで、テザリングを 5GHz で使うためのツールです。
A tool to keep the Wi-Fi hotspot on 5GHz on the OPPO devices.

## 使い方 / How to use
- パーソナルホットスポットをオンにする前にLoopをStartして、クイック設定またはアプリ内のDirect Hotspotにてオンにします。

## 動作確認済み端末 / Supported devices

- Find X9 Pro CPH2791 ColorOS17.0.1.201 TempRoot
- OnePlus 12 CPH2581 ColorOS17.0.0.100 TempRoot
  
## 注意 / Notes

- 6GHz は Find X9 Pro ではフレームワーク上は起動するものの実際には電波が出ないことを確認済みです（実験的機能）
- OnePlus 12にてこのアプリを起動していると設定からHotspotがオンにできないようです。
- root を使うアプリです。自己責任でどうぞ

## 何をするアプリか / What it does

OPPO の ColorOS には地域ゲートがあり、日本の SIM を挿していると
`com.oplus.server.wifi.hotspot.OplusSoftapP2pBandControl` がテザリング開始のたびに
`oplus.softap.band` プロパティを `2G` に書き換えて、ホットスポットを 2.4GHz に落としてしまいます。

このアプリは常駐サービス（フォアグラウンドサービス）が 2 秒ごとに
`oplus.softap.band=5Gband1orband4` を書き戻し続けることで、5GHz テザリングを維持します。

- キーパーループ常駐化：アプリを閉じても動作。再起動後も自動復帰し、TempRoot 適用後に自動で root を掴みます。停止は通知からも可能
- WPA3 強制：システムテザリングの保存設定（WifiConfigStoreSoftAp.xml）を WPA3 のみに書き換えて維持
- ホットスポット直接起動：`cmd wifi start-softap` で SSID/パスワード/帯域を指定して起動
- Xposed モジュール内蔵：system_server の `isSoftapInOnly2GRegion()` をフックして常に `false` を返す（legacy / libxposed 両対応）。対応環境ではループなしで 5/6GHz 化可能

## 動作環境 / Requirements

- root required（TempRoot可）
- 再起動後の自動復帰には、OS 設定でこのアプリの「自動起動」許可とバッテリー最適化の除外を推奨

## ビルド / Build

Gradle は使わず、EC
J + d8 + aapt2 のシェルスクリプトでビルドします（Linux / macOS / WSL）。

必要なもの：

- JDK 17 以上（`java` / `keytool` が PATH にあること）
- Android SDK（build-tools と platform android-34）。場所が標準でない場合は `ANDROID_SDK_ROOT` を設定

```bash
./build.sh
# -> build/SoftAP5G-v1.0.apk
```

ECJ（Eclipse Compiler for Java）と Xposed 系 API（libxposed API 102 / Xposed API 82）は
初回ビルド時に自動ダウンロードされます。
署名用 keystore が無い場合は debug keystore が自動生成されます（`build/debug.keystore`）。
自分の keystore を使う場合は `KEYSTORE=/path/to/keystore ./build.sh`。

## ライセンス / License

MIT License（[LICENSE](LICENSE) 参照）

## 作者 / Author

tenn（X: [@tenn_zip](https://x.com/tenn_zip)
