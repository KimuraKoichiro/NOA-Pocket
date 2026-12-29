# ビルド、試験、リリース

## ビルド手順

Linux x86_64、JDK 21、Git、Ninja、Cコンパイラ、Android SDKコマンドラインツールを使用する。Android 14（API 34）以上に対応。compileSdkとtargetSdkは36。AGP 8.11.2、Gradle 8.14.3、KotlinとComposeコンパイラ2.2.21、Material 3 1.3.2を使用した。[AGP互換表](https://developer.android.com/build/releases/agp-8-11-0-release-notes)と[Kotlin Gradle互換表](https://kotlinlang.org/docs/gradle-configure-project.html)を参照。最新版への追従よりも再ビルド可能な検証済み組み合わせを固定した。

```sh
git clone https://github.com/KimuraKoichiro/NOA-Pocket.git
cd NOA-Pocket
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" "platform-tools" "platforms;android-36" "build-tools;35.0.0" "ndk;27.3.13750724" "cmake;3.22.1"
export PATH="$ANDROID_HOME/cmake/3.22.1/bin:$ANDROID_HOME/platform-tools:$PATH"
scripts/core.sh
scripts/host.sh
./gradlew assembleDebug testDebugUnitTest assembleDebugAndroidTest lintDebug
scripts/dist.sh
```

JAVA_HOMEとANDROID_HOMEを事前に設定する。Android Studioから実行する場合も最初にscripts/core.shでmGBAを取得する。vendor/mgbaはコミット対象外。CIは別にClangの静的解析とAndroid 14での画面テストを実行する。distに出力するファイルはデバッグ署名である。ソースの版が同じでも署名鍵が異なるAPKのハッシュは一致しない。

## 試験仕様と結果

|番号|手順と期待値|ローカル結果|
|---|---|---|
|T01|scripts/host.shで自作ARM命令をmGBAに入力し600フレーム実行。赤画素、ステレオPCM数、32 KiB SRAM読取、ステート復元、長さ不正拒否、リセット、チート登録解除、ARMのSTRBによるSRAM新規書き込みを確認|合格。ステート読込時にmGBAから未設定DMAアドレスの警告あり|
|T02|PadTestで中心と右、斜め2方向のキー値を照合|1件合格|
|T03|VaultTestで8世代の保存から直近5世代、二重保存、破損、未確定の世代、11枠、別ROMを確認|2件合格|
|T04|VersionTestで版番号、任意ルール、仮更新中の例外、再オープン、旧版の独立を確認|2件合格|
|T05|SearchTestで16ビット符号付き増加と変化の絞り込みを確認|1件合格|
|T06|BackupTestで中断ZIP拒否、確認前の現行保持、切り替えと復帰を確認|1件合格|
|T07|ScaleTestで境界と隅の画素を確認|1件合格|
|T08|scripts/dist.shで署名・16 KiB zipalign・対象libnoa.so・SHA-256を各APKで確認|3種類合格|
|T09|初期状態のAPI 34・35 x86_64エミュレーターに対してscripts/screens.shを実行。合成した自作ROMとセーブから全44画面を直接表示。ゲームの2点の画素差、A→Bスライドと解除、TURBOの2回タップも検査。shotsにUI番号付きのPNG44枚、statusにNOA_SCREEN_OKが必要|GitHub Actionsで実行。全経路の遷移、全項目のタップや全言語の検証を含まない|
|T10|Galaxy S25 Ultraと別端末で音声、RTC、振動、複数指、USBとBluetooth切断、録画の再生、発熱、電力、持続FPS、入力遅延を測定|未実施|
|T11|実機で保存中のプロセス終了、容量枯渇、プロバイダー失敗、権限剥奪、異種セーブ、RetroArchとの往復を確認|未実施|
|T12|登録済みOAuthアプリで2端末の別進行とオフライン、署名の異なるAPK、ABI違い、ハッシュ不一致、正常更新を確認|未実施|
|T13|日英、大小画面、3テーマ、大きな文字、読み上げ、画面回転制約、ゲーム中設定変更を確認|網羅未実施|
|T14|ビルド後 bash docs/verification/recovery.sh を実行。非互換セーブを拒否後、仮更新先だけを書き換えたプロセスを終了コード86で強制終了。別JVMで旧ROM・セーブの全バイトを比較。退避不能時も再検査|合格。Linux上のファイル処理のみ|

ホスト性能の測定はLinux x86_64のRelease最適化済みJNIで、同じテストを別JVMで5回実行した。600フレームごとの実行時間は951.14、423.00、408.03、400.93、541.24 ms、中央値423.00 ms。各回963,010個の16ビットPCMサンプルが生成された。描画は1画素とループのみ。端末の実ゲーム、画面描画性能、可聴音声、音声遅延、録画負荷の測定ではない。試験中に他のビルド処理も走っていた。

## リリース手順

1. 配布前にT10～13を含む未試験、保存互換性、署名、依存関係のライセンスとソース提供条件を確認する。アプリのversionCodeを単調増加させ、versionNameをタグの数字部分と一致させる。
2. 正規鍵をオフラインで保管し、署名時のみ安全な環境に渡す。鍵、パスワード、トークンはコミットしない。Google CloudでDrive APIを有効化し、io.noa.pocketと実際の配布証明書のSHA-1にAndroid OAuthクライアントを登録する。
3. scripts/core.shと ./gradlew clean assembleRelease を実行する。各app-ABI-release-unsigned.apkをzipalign -P 16で整列後、同一の配布鍵でapksigner signを実行しapp-ABI-release.apkとして保存する。署名時は対話式の入力かCIシークレットを使用する。署名後のAPKを改変しない。
4. scripts/dist.sh release を実行する。apksigner verify --print-certsのSHA-256が保管した証明書と一致することを別途確認する。旧版からの更新および保存互換性を検証する。
5. 承認後のみ、GitHub Releasesにv付きの版タグ、変更点、対応ABI、互換性、3 APK、SHA256SUMS.txt、通知・対応ソースの取得先を掲載する。同版のソースとmGBAの正確なソースを継続公開する。デバッグAPKを正規リリースに使用しない。
6. 障害時は配布を停止し、以前のソースとコアを使った修正版をより大きいversionCodeで再署名する。データ形式が新しい場合は移行検証を先に行う。アンインストールによる巻き戻しを指示しない。

## 証跡

- [ホスト測定](results/host.txt)、[単体テスト](results/tests.txt)、[障害注入](results/recovery.txt)、[Lint](results/lint.txt)、[APK検証](results/package-check.txt)、[ローカルビルドのSHA-256](results/SHA256SUMS.txt)
- [API 34実行とスクリーンショット取得](https://github.com/KimuraKoichiro/NOA-Pocket/actions/runs/52025549128) は b031213 を使用。後続の 9c71b56 では配布対象ABIのフィルターと配布スクリプトだけを変更した。
- [配布対象ABIを限定したビルド](https://github.com/KimuraKoichiro/NOA-Pocket/actions/runs/52025840231) とローカルのビルドはデバッグ署名が異なる。署名をまたいで上書き更新できない。
- [0.1.1のAndroid 14・15試験](https://github.com/KimuraKoichiro/NOA-Pocket/actions/runs/52433615427) は 979d740 を使用。アプリのライト→ダーク→ライト、ゲーム中のシルバー→暗色→シルバーの各段階でステータスバーとナビゲーションバーの表示フラグを検査。Android 14の表示は [画面一覧](SCREENS.md) を参照。ローカルデバッグAPKは [0.1.1のSHA-256](results/SHA256SUMS-0.1.1.txt) で確認できる。
- [Android設定画面との比較](https://github.com/KimuraKoichiro/NOA-Pocket/actions/runs/52434254748) ではAndroid 15のPixel 2仮想端末で明暗とも時計と電池が読めることを確認。Pixel 6仮想端末ではアプリをインストールする前の標準設定画面でも時刻とアイコンの下端が欠けた。白飛びとは別の制約として記録する。実機での再現は未確認。
