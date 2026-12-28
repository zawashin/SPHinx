# SPH描画のNumViz利用版

Museが作成したSPHコード3件の描画を、NumVizを利用する形に置き換えた版です。
計算エンジンは変更していません。既存成果物
（`isph-dam-break`、`isph-cavity-flow`、`marginal-ice-zone-sph` の従来版）は
上書きしていません。

工程3（2026-12-28）で、ヒートマップ用カラーマップ
`HeatmapColorMap256`（明度が単調な順序型、暗い紫→黄）を3プロジェクトへ
組み込みました。その後、本人の指定で制御点カラーマップ
（青→緑→赤／黒→灰→白／濃い青→オフホワイト→濃い赤）の256段階版を
追加し、既定の色表を青→緑→赤の `BlueGreenRedColorMap256` に変更
しました。さらに「青、緑、赤は途中をもう少し明るくして」という指定で、
青緑赤系は青→シアン→緑→黄→赤の5制御点版に変更しています
（既定色表は同じクラスの明るい版です）。色表は `-Dnumviz.colormap=...` で切り替えられます
（選択肢は下記「値→色添字変換の仕様」）。詳細は末尾の
「工程3: HeatmapColorMap256 の組み込み」と
「制御点カラーマップの組み込み」を参照してください。
カラーマップ自体の設計とテストは
`numviz-heatmap-colormaps/README.md` にあります。

## 構成

| フォルダ | 内容 |
|---|---|
| `isph-dam-break/` | 2次元ISPH水柱崩壊。`LiveViewer` と `ParticleViewer` をNumViz化 |
| `isph-cavity-flow/` | 2次元ISPH蓋駆動キャビティ流れ。`LiveViewer` と `ParticleViewer` をNumViz化 |
| `marginal-ice-zone-sph/` | Gutfraind & Savage (1997) 追試。`LiveViewer`（直線MIZ）と `VortexLiveViewer`（渦風）をNumViz化 |

各プロジェクトは単独でビルドできる形にし、NumVizソースを各プロジェクトの
`numviz/` に同梱しています（共通フォルダ1か所にはしていません）。

### NumViz複製の出所

- 出所: 本人のGitHubリポジトリ `zawashin/NumViz`（非公開）の
  `src/main/java/numviz/`、2026-12-28取得分です。
- 同梱範囲: コア14クラス（`ColorMap`、`NvPainter`、`NvPanel`、
  `Rgb3/4/8bit`、`RgbNbit`、`Rainbow3/4/8bit`、`RainbowNbit`、
  `CoolWarm8bit`、`FrenchCoolWarm8bit`、`GrayScale8bit`）の
  複製です。ただし `GrayScale8bit` は、2026-12-28に `white`／`black` 添字の逆転を修正した版（NumVizの修正ブランチ `fix/grayscale-white-black-remove-idea` と同じ内容）に置き換えています。
- 工程3で追加した `HeatmapColorMap.java` と `HeatmapColorMap256.java`、
  および制御点方式の `ThreePointColorMap.java`、
  `BlueGreenRedColorMap256.java`、`BlackGrayWhiteColorMap256.java`、
  `DarkBlueOffWhiteDarkRedColorMap256.java` は、NumViz の複製ではなく
  新規作成した拡張クラスです（各プロジェクトの `numviz/` に
  20ファイルあります）。
- `sample/` は含めていません。NumVizのpomはJava 25指定で、
  sampleにはJava 21でコンパイルできない無名変数が含まれるためです。
  コア14クラスにはJava 25構文が無く、JDK 21でコンパイルできます。
- NumViz本体の公開設定に合わせる前提の複製です。

### 追加・変更したファイル（各プロジェクト共通の考え方）

- `NvColorScale.java`（新規）: 値からColorMap添字への変換とカラーバー描画。
  色表の選択 `defaultColorMap()` を持ち、既定は本人の指定による
  `BlueGreenRedColorMap256`（青→シアン→緑→黄→赤）です。選択肢は下記のとおりです。
- `RenderCheck.java`（新規）: ヘッドレス検証用。既知の合成スナップショットを
  PNGへ描画し、変換の不変条件と非白ピクセル数を数値で確認します。
- `LiveViewer.java` / `VortexLiveViewer.java` / `ParticleViewer.java`（置換）:
  描画本体をNumViz化した版です。クラス名と入口（`start()`、`publish()`、
  `main()` の引数）は従来版と同じです。
- 計算エンジン（ソルバー、`Particle`、`Vector2`、`Line`、`IceParticle`）は
  従来版とバイト単位で同一です（`cmp` で確認済み）。

## ビルド・実行方法（JDK 21前提）

```bash
export JAVA_HOME=~/workspace/tools/jdk-21.0.13.1+2
export PATH=$JAVA_HOME/bin:$PATH

# 水柱崩壊
cd isph-dam-break
javac -d classes *.java numviz/*.java
java -cp classes IsphDamBreak --self-test
java -cp classes IsphDamBreak --live
java -cp classes ParticleViewer particles.csv.gz
java -cp classes ParticleViewer --snapshot particles.csv.gz 0.40 snapshot.png
java -Djava.awt.headless=true -cp classes RenderCheck render-check.png

# キャビティ流れ
cd ../isph-cavity-flow
javac -d classes *.java numviz/*.java
java -cp classes IsphCavityFlow --live
java -cp classes ParticleViewer particles.csv.gz
java -Djava.awt.headless=true -cp classes RenderCheck render-check.png

# MIZ・渦風
cd ../marginal-ice-zone-sph
javac -d classes *.java numviz/*.java
java -cp classes MizSph --zeta 25 --rheology mohr --eta-max 1e11 --mu-wall 0.3 --live
java -cp classes VortexSph --eta-max 1e11 --dt 69 --live
java -Djava.awt.headless=true -cp classes RenderCheck miz.png vortex.png
```

ソルバーのオプションは従来版と同じです（従来版READMEを参照してください）。
ウィンドウ表示（`--live`、引数付き `ParticleViewer`）は、こちらの環境が
ヘッドレスのため**未確認**です。描画内容はBufferedImageへのレンダリングと
PNG化で確認しています。

## 従来版との差分

| 項目 | 従来版 | NumViz版 | 備考 |
|---|---|---|---|
| 描画先 | `JPanel.paintComponent` で画面へ直接描画 | `NvPainter` の二重BufferedImageへ `render()`＋`swap()`、`NvPanel` が表示 | NumVizに置換 |
| 色表 | `Color.getHSBColor` で都度生成 | 色表の表を引く（工程2時点は NumViz `Rgb8bit`、工程3で既定を `HeatmapColorMap256` へ変更、その後本人の指定で既定を `BlueGreenRedColorMap256`（青→緑→赤、後に途中を明るくした青→シアン→緑→黄→赤の5制御点版）へ変更。`-Dnumviz.colormap=...` で切替可） | NumVizに置換。色味は従来と異なります |
| 座標変換 | 各ビューアで原点・スケールを自前計算 | `NvPainter` の `scale`/`xOffset`/`yOffset` と `getXY()` | NumVizに置換 |
| PNG保存 | `BufferedImage`＋`ImageIO` を自前で用意 | `NvPainter.saveImageAsPng()` | NumVizに置換 |
| 値→色変換 | 比率を切り取ってHSB色へ | `NvColorScale` が正規化・切り取り・添字化 | NumVizにAPIが無いため描画側で実装 |
| 粒子・壁・輪郭・矢印・文字 | `Graphics2D` で描画 | 同じ手順を `Painter.render()` 内で `g2` に対して描画 | NumVizに部品が無いため残置 |
| カラーバー | 水柱・キャビティのファイルビューワーのみ | 全ビューアに追加。色はColorMapの表を使用 | 部品はNumVizに無く、描画は `NvColorScale` |
| 再描画の依頼 | 描画スレッドがEDTへ `repaint()` | 同じ（render＋swapの後に `panel.repaint()`） | `NvPanel` は再描画要求を出さないため配線側の補い |
| ウィンドウ・操作部 | `JFrame`＋ボタン等を自前で生成 | 同じ | `NvFrame` がNumVizに無いため配線側の補い |
| 表示サイズ | パネルサイズに追従して再計算 | Painterの固定サイズ（1000×700、760×760、1100×620）で描画し、`NvPanel` が表示時に拡縮 | ウィンドウを広げると画像が引き伸ばされます |
| スナップショット受け渡し | `AtomicReference`、描画は最新のみ | 同じ | 計算経路から分離したままです |

色付け量と範囲は従来版と同じです。

- 水柱崩壊: 圧力 0〜4905 Pa（ρgH）。
- キャビティ流れ（ライブ）: 速度の大きさ 0〜蓋速度。
  ファイルビューワーは圧力で、範囲はファイルヘッダーの
  `pressureMin`〜`pressureMax`（無ければ 0〜ρgH）。
- 直線MIZ・渦風: 圧力 0〜当該スナップショットの最大圧力（従来どおり動的）。

## 値→色添字変換の仕様（`NvColorScale`）

NumVizの `ColorMap` には値から色を引くAPI、値域、範囲外・NaNの扱いが
無いため、次を描画側の仕様として明示します。

- 正規化: `t = (value - min) / (max - min)`。`max <= min` の場合は `t = 0`。
- 範囲外: `t` を [0, 1] に切り取ります。下限未満は添字0、上限超過は
  添字 `numColors - 1` です。+Infinityは上限、-Infinityは下限として扱います。
- 添字: `round(t * (numColors - 1))`。有効範囲は 0..numColors-1 で、
  表の末尾にある白・黒枠（添字 numColors 以上）は使いません。
- NaN: 色表に無いマゼンタで描き、異常値を見分けられるようにします。
- 使用する色表は既定で `BlueGreenRedColorMap256`
  （256色、青 `#0000FF` → シアン `#00FFFF` → 緑 `#00FF00` →
  黄 `#FFFF00` → 赤 `#FF0000` の5制御点）です。
  `-Dnumviz.colormap=...` で次の色表を選択できます。未知の値は
  既定に倒します。
  - `bluegreenred256`（既定）: 青→シアン→緑→黄→赤。大きさの表示。
  - `blackgraywhite256`: 黒→灰→白。単調量・グレースケール印刷。
  - `darkblueoffwhitedarkred256`: 濃い青 `#1F3A93` → オフホワイト
    `#F7F3E8` → 濃い赤 `#A52A2A`。符号付き量の発散型。
    既存の `FrenchCoolWarm8bit`（純青→純白→純赤）のような
    フランス国旗的な鮮やかさを避けた配色です。
  - `heatmap256`: viridis系（暗い紫→黄、明度が単調）。
  - `rgb8bit`: 従来の `Rgb8bit`（青→水色→緑→黄→赤）。
  `GrayScale8bit` は白黒添字が逆転している（工程1の指摘）ため使っていません。

## 検証結果（工程2時点、2026-12-28、JDK 21、ヘッドレス）

工程3と制御点カラーマップの組み込み後の再検証は末尾の節にあります。
下表の `render-check-live.png`、`render-check-miz.png`、
`render-check-vortex.png` は、現在の既定色表
`BlueGreenRedColorMap256`（青→シアン→緑→黄→赤）で再生成済みです
（非白ピクセル数は同一）。`render-check-viewer.png` 2件は工程2時点の
画像（`Rgb8bit` の色）のままです。

### コンパイル

3プロジェクトとも `javac -d classes *.java numviz/*.java` で成功しました。
zip展開先からの再ビルドも確認しています（下記）。

### ヘッドレスPNGレンダリング（目視確認済み）

`RenderCheck` の合成スナップショット（既知配置）と、従来版の出力ファイル
からのスナップショットを描画し、画像を実際に読んで確認しました。
同梱の `render-check-*.png` がその画像です。

| 画像 | 内容 | サイズ | 非白ピクセル |
|---|---|---|---|
| `isph-dam-break/render-check-live.png` | 水柱25×50=1250個、静水圧（現在は上青・中緑・下赤）、壁・水槽輪郭・カラーバー | 1000×700 | 66,661（9.5%） |
| `isph-dam-break/render-check-viewer.png` | 従来版 `particles.csv.gz` の t=0.40 s（frame 41/201）。前線が右壁に到達し跳ね上がり | 1100×620 | — |
| `isph-cavity-flow/render-check-live.png` | 50×50=2500個、vx=y（現在は下青・中緑・上赤）、壁・蓋の太線と矢印 | 760×760 | 411,546（71.3%） |
| `isph-cavity-flow/render-check-viewer.png` | 従来版 `particles.csv.gz` の t=22.50 s（frame 46/46）、圧力 -500〜500 Pa | 1100×620 | — |
| `marginal-ice-zone-sph/render-check-miz.png` | 16×16=256個、圧力は壁側で最大（現在は左青・中緑・右赤）、自由表面（破線）と固体壁 | 760×760 | 266,711（46.2%） |
| `marginal-ice-zone-sph/render-check-vortex.png` | 30×30=900個、圧力は中心で最大の放射分布 | 760×760 | 205,423（35.6%） |

`NvColorScale` の不変条件（下限→添字0、上限→添字255、中点→添字128、
範囲外・±Infinityの切り取り、NaN→添字-1かつマゼンタ、`max<=min`→添字0）は
3プロジェクトの `RenderCheck` で全て合格しました。

### 計算結果の従来版との一致（非ライブ実行）

従来版とNumViz版を同じ条件で短時間実行し、出力CSVを比較しました。
いずれも**バイト単位で一致**しました。

| 対象 | 条件 | 結果 |
|---|---|---|
| 水柱崩壊 | `--end 0.2 --interval 0.05 --plain-csv` | CSV 6,878行が一致。t=0.20 s、220ステップ、front=0.573 m、maxSpeed=2.986 m/s |
| キャビティ流れ | `--max-time 1.0 --interval 0.5 --plain-csv` | CSV 8,144行が一致。t=1.00 s、168ステップ、maxSpeed=0.871 m/s、KE=0.017358 |
| 直線MIZ | `--hours 1`（既定: ζ=25°、Mohr-Coulomb、ηmax=3e10、μwall=0.3） | プロファイルCSV 17行が一致。meanVy=0.0594 m/s、maxP=5259 Pa |
| 渦風 | `--days 1` | 粒子・動径・半解析解CSVが一致。summaryは実行時間列を除き一致。1252ステップ、maxP=1537 Pa |

自己テスト（`--self-test`）も4ソルバーとも合格しました
（水柱: 流体1250・壁618、キャビティ: 流体2500・壁636、
MIZ・渦風: `SELF-TEST OK`）。

### zip展開からの再ビルド

`sph-numviz.zip` を展開し、3プロジェクトのコンパイルと
`RenderCheck` の実行（PNG生成と非白ピクセル数）が
上記と同じ数値になることを確認しました。

## 工程3: HeatmapColorMap256 の組み込み（2026-12-28）

- 追加ファイル: 各プロジェクトの `numviz/HeatmapColorMap.java` と
  `numviz/HeatmapColorMap256.java`（新規作成した拡張クラス。
  8・16段階版は `numviz-heatmap-colormaps` のみにあります）。
  既存コア14クラスの無改変複製は変更していません（取得元と差分なしを再確認）。
- 既定の色表を `Rgb8bit` から `HeatmapColorMap256` へ変更しました。
  理由は明度の単調性です（`Rgb8bit` は OKLab 明度が非増加になる段が
  136/255 あり、グレースケールや色覚特性によって順序が読み取れません。
  `HeatmapColorMap256` は明度・相対輝度・グレースケール値が全段で
  狭義単調です。測定値は `numviz-heatmap-colormaps/README.md`）。
  従来色へは `-Dnumviz.colormap=rgb8bit` で戻せます。選択は
  `NvColorScale.defaultColorMap()` に集約し、6つのビューア
  （LiveViewer×3、ParticleViewer×2、VortexLiveViewer）はこれを呼びます。
- 計算エンジン、色付け量と範囲、座標変換、粒子・壁・カラーバーの
  描画手順は変更していません。

### 組み込み後の再検証（JDK 21、ヘッドレス）

- コンパイル: 3プロジェクトとも `javac -d classes *.java numviz/*.java`
  で成功しました。
- ヘッドレスPNG: `RenderCheck` を再実行し、`render-check-live.png`（水柱・
  キャビティ）、`render-check-miz.png`、`render-check-vortex.png` を
  再生成して目視確認しました。色の向き（低圧・低速が暗い紫、高圧・高速が黄）と
  カラーバーの一致を確認しています。非白ピクセル数は組み込み前と同一です
  （66,661 / 411,546 / 266,711 / 205,423）。`NvColorScale` の不変条件に
  加え、既定色表が `HeatmapColorMap256` であること、端点
  （`#440154` / `#FDE725`）、グレースケール単調性を `RenderCheck` で
  確認しています。`-Dnumviz.colormap=rgb8bit` 指定時に `Rgb8bit` が
  選ばれることも確認しました。
- 計算結果の組み込み前との一致: 組み込み前に取得した非ライブ短時間実行の
  出力と比較しました。
  - 水柱崩壊 `--end 0.2 --interval 0.05 --plain-csv`: CSV 6,878行が
    バイト単位で一致（標準出力も一致）。
  - キャビティ流れ `--max-time 1.0 --interval 0.5 --plain-csv`:
    CSV 8,144行がバイト単位で一致（標準出力も一致）。
  - 直線MIZ `--hours 1`: プロファイルCSVがバイト単位で一致
    （標準出力は実行時間表示を除き一致）。
  - 渦風 `--days 1`: 粒子・動径・半解析解CSVがバイト単位で一致。
    summaryは実行時間列のみ異なります（2.68 s → 2.80 s）。
- 自己テスト: 水柱（流体1250・壁618）とキャビティ（流体2500・壁636）の
  `--self-test` が合格しました。
- `sph-numviz.zip` を更新し、展開先からの再ビルドと `RenderCheck` 再実行を
  確認しています。

## 制御点カラーマップの組み込み（2026-12-28）

本人の指定「低い順から、青・緑・赤／黒・灰・白／
青（若干黒みがかったもの）・白（オフホワイト）・
赤（若干黒みがかったもの）に変化するもの」に対応する追加です。

- 追加ファイル: 各プロジェクトの `numviz/ThreePointColorMap.java`、
  `numviz/BlueGreenRedColorMap256.java`、
  `numviz/BlackGrayWhiteColorMap256.java`、
  `numviz/DarkBlueOffWhiteDarkRedColorMap256.java`
  （新規作成した拡張クラス。8・16段階版は
  `numviz-heatmap-colormaps` のみにあります）。
  既存コア14クラスの無改変複製は変更していません。
- 既定の色表を `HeatmapColorMap256` から、本人の指定に合わせて
  `BlueGreenRedColorMap256`（青 `#0000FF` → 緑 `#00FF00` →
  赤 `#FF0000`）へ変更しました。選択は
  `NvColorScale.defaultColorMap()` に集約し、
  `-Dnumviz.colormap=bluegreenred256`（既定）/
  `blackgraywhite256` / `darkblueoffwhitedarkred256` /
  `heatmap256` / `rgb8bit` で切り替えられます。未知の値は既定に倒します。
- 計算エンジン、色付け量と範囲、座標変換、粒子・壁・カラーバーの
  描画手順は変更していません。

### 組み込み後の再検証（JDK 21、ヘッドレス）

- コンパイル: 3プロジェクトとも `javac -d classes *.java numviz/*.java`
  で成功しました。
- ヘッドレスPNG: `RenderCheck` を既定色表で再実行し、
  `render-check-live.png`（水柱・キャビティ）、`render-check-miz.png`、
  `render-check-vortex.png` を再生成して目視確認しました。
  低値が青、中間値が緑、高値が赤であることと、カラーバーとの一致を
  確認しています。非白ピクセル数は組み込み前と同一です
  （66,661 / 411,546 / 266,711 / 205,423）。
  `RenderCheck` の色表確認も新しい既定に合わせて更新し
  （青緑赤は端点と中央の緑優位、黒灰白は純灰色と単調性、
  濃青オフ白濃赤は端点と中央の明るさ、viridis系は端点と
  グレースケール単調性）、5つの選択肢と未知の値のすべてで
  期待どおりの色表が選ばれることを確認しました。
  `render-check-viewer.png` 2件は工程2時点の画像（`Rgb8bit` の色）の
  ままです。
- 計算結果の従来版との一致: 従来版とNumViz版を同じ条件で短時間実行し、
  出力を比較しました。
  - 水柱崩壊 `--end 0.2 --interval 0.05 --plain-csv`: CSV 6,878行と
    標準出力がバイト単位で一致。
  - キャビティ流れ `--max-time 1.0 --interval 0.5 --plain-csv`:
    CSV 8,144行と標準出力がバイト単位で一致。
  - 直線MIZ `--hours 1`: プロファイルCSVがバイト単位で一致
    （標準出力は実行時間表示のみ異なります）。
  - 渦風 `--days 1`: 粒子・動径・半解析解CSVがバイト単位で一致。
    summaryと標準出力は実行時間のみ異なります。
- `sph-numviz.zip` を更新し、展開先からの再ビルドと `RenderCheck`
  再実行を確認しています。


### 青緑赤系を明るくした版への更新（2026-12-28）

本人の指定「青、緑、赤は途中をもう少し明るくして」に対応し、
`BlueGreenRedColorMap256` の制御点を青 `#0000FF` → 緑 `#00FF00` →
赤 `#FF0000` の3点から、青 → シアン `#00FFFF`（t=0.25）→ 緑（t=0.5）→
黄 `#FFFF00`（t=0.75）→ 赤の5点に変更しました。補間は従来どおり
OKLab色空間の区分線形です。t=0.25付近は `#00AABF` 付近
（OKLab明度 L=0.6763）から `#00FFFE`（L=0.9051）へ、t=0.75付近は
`#D0A800` 付近（L=0.7462）から `#FEFF00`（L=0.9672）へ明るくなって
います。基底 `ThreePointColorMap` に多制御点用コンストラクタを追加し、
黒灰白系と濃青オフ白濃赤系の挙動は変えていません。クラス名と
`-Dnumviz.colormap=bluegreenred256` の選択方法も従来どおりです。

- 更新ファイル: 各プロジェクトの `numviz/ThreePointColorMap.java` と
  `numviz/BlueGreenRedColorMap256.java`（`numviz-heatmap-colormaps`
  の更新版と同一）。`RenderCheck` には t=0.25付近がシアン寄り、
  t=0.75付近が黄寄りであることの確認を追加しました。
- 再検証: 3プロジェクトともコンパイル成功。`RenderCheck` を既定色表で
  再実行し、PNG4枚（水柱・キャビティ・MIZ・渦）を再生成して
  目視確認しました。低値が青、中間値が緑、高値が赤で、途中が
  シアンと黄を経て明るく変化することと、カラーバーとの一致を
  確認しています。非白ピクセル数は従来と同一です
  （66,661 / 411,546 / 266,711 / 205,423）。計算エンジンは
  変更していません。
- `sph-numviz.zip` を更新し、展開先からの再ビルドと `RenderCheck`
  再実行を確認しています。

## 未確認事項

- ウィンドウ表示そのもの（`--live` の画面、一時停止・再生速度の操作、
  ファイルビューワーの再生・スライダー）はヘッドレス環境のため未確認です。
  描画内容はPNGで確認済みで、操作部は従来版の配線をそのまま使っています。
- ウィンドウをリサイズした際の見え方（固定サイズ画像の拡縮）は未確認です。
