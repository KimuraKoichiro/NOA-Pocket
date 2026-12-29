Android 14以上向けの **開発版（デバッグ署名）** です。Galaxy S25 Ultraには **NOA-Pocket-0.1.1-arm64-v8a.apk** を選んでください。

## 変更点

- 通知バーの時計とアイコンを、テーマや筐体の明るさに合わせて黒と白に切り替えます。
- 上下の筐体を同じ高さにし、ヒンジを中央に移動しました。
- 十字キー、A・B、L・Rと下部ボタンの位置とタッチ判定を調整しました。既存の個別配置は保持されます。

## 更新方法

前回のGitHubプレリリース v0.1.0-dev.1 と同じ署名です。先にセーブをバックアップし、アプリをアンインストールせずに上書きしてください。別の署名のAPKからは上書きできません。

| ファイル末尾 | 対象 |
|---|---|
| arm64-v8a.apk | Galaxy S25 Ultraなどの64ビットARM端末 |
| x86_64.apk | x86_64エミュレーターなど |
| universal.apk | 上記の両方 |

Android 14・15の仮想端末で表示と切り替えを確認しました。Android 15のPixel 6仮想端末では標準設定画面でも時計の下端が欠ける現象があります。Galaxy S25 Ultra実機では未検証です。ROM・BIOSは含みません。

[画面一覧](https://github.com/KimuraKoichiro/NOA-Pocket/blob/v0.1.1-dev.1/docs/SCREENS.md) ・ [試験記録](https://github.com/KimuraKoichiro/NOA-Pocket/blob/v0.1.1-dev.1/docs/VERIFY.md) ・ [ライセンス](https://github.com/KimuraKoichiro/NOA-Pocket/blob/v0.1.1-dev.1/THIRD_PARTY_NOTICES) ・ [mGBA 0.10.5 ソース](https://github.com/mgba-emu/mgba/tree/26b7884bc25a5933960f3cdcd98bac1ae14d42e2)
