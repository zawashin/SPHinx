# SPHinx

SPHコード3件を、パッケージを分けて1つのMavenプロジェクトにまとめた版です。
描画には、Maven依存としてNumVizを利用します。計算エンジン自体は、パッケージ分離前の版から
変更していません。

## 構成

| パッケージ | 内容 | 主な入口 |
|---|---|---|
| `sph.dambreak` | 2次元ISPH水柱崩壊 | `sph.dambreak.IsphDamBreak` |
| `sph.cavity` | 2次元ISPH蓋駆動キャビティ流れ | `sph.cavity.IsphCavityFlow` |
| `sph.miz` | Marginal Ice Zone SPH（直線MIZ・渦風） | `sph.miz.MizSph`、`sph.miz.VortexSph` |

`Particle`、`LiveViewer`、`RenderCheck`など同名のクラスがありますが、
所属パッケージが異なるため、完全修飾名は重複しません。NumVizのソースは
このリポジトリには同梱せず、GitHubリポジトリ `zawashin/NumViz` の
Mavenアーティファクト `zawashin:NumViz:1.0-SNAPSHOT` へ依存します。

```text
SPHinx/
├── pom.xml
└── src/main/java/
    └── sph/
        ├── cavity/
        ├── dambreak/
        └── miz/
```

## ビルド

JDK 25を前提とします。NumVizはMaven Central等へ公開されていないため、
先にNumVizリポジトリで `mvn install` を実行し、ローカルのMavenリポジトリへ
入れてください。

```bash
# NumVizリポジトリで
mvn install

# SPHinxリポジトリで
mvn compile
```

IntelliJ IDEAでは、リポジトリのルートにある `pom.xml` を開いて
Mavenプロジェクトとして読み込んでください。

## 実行例

通常実行では、計算しながら `LiveViewer` を表示するのが既定です。
画面を表示せず計算だけ実行する場合は `--no-live` を付けてください。
従来の `--live` も互換性のため使えます。`--self-test` と `--sweep` は
画面を表示しません。画面を表示できない環境では、通知を出して
LiveViewerなしで計算します。MIZの通常実行はLiveViewer表示が既定のため、
プロファイルやsummaryをファイルへ書く場合は `--no-live` が必要です。

### 水柱崩壊

```bash
java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.dambreak.IsphDamBreak --self-test
java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.dambreak.IsphDamBreak --out dam-break-particles.csv.gz
java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.dambreak.ParticleViewer dam-break-particles.csv.gz
java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.dambreak.ParticleViewer --snapshot dam-break-particles.csv.gz 0.40 snapshot.png
```

水柱崩壊では、右壁衝突時の圧力スパイク、壁貫入、過大な飛沫を抑えるため、
Monaghan型人工粘性を係数 `0.05` で既定有効にしています。
無効化する場合は `--art-visc 0` を指定してください。
キャビティ流れの人工粘性は既定では無効のままです。

### キャビティ流れ

```bash
java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.cavity.IsphCavityFlow --self-test
java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.cavity.IsphCavityFlow --out cavity-particles.csv.gz
java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.cavity.ParticleViewer cavity-particles.csv.gz
```

### Marginal Ice Zone SPH

```bash
java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.miz.MizSph --self-test
java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.miz.MizSph --zeta 25 --rheology mohr --eta-max 1e11 --mu-wall 0.3 --out-dir results/miz
java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.miz.VortexSph --self-test
java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.miz.VortexSph --eta-max 1e11 --dt 69 --out-dir results/vortex
```

### 描画確認

```bash
java -Djava.awt.headless=true -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.dambreak.RenderCheck render-check-dam-break.png
java -Djava.awt.headless=true -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.cavity.RenderCheck render-check-cavity.png
java -Djava.awt.headless=true -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.miz.RenderCheck render-check-miz.png render-check-vortex.png
```

## 色表

既定の色表は `BlueGreenRedColorMap256`
（青→シアン→緑→黄→赤）です。`-Dnumviz.colormap=...` で切り替えられます。

- `bluegreenred256`（既定）
- `blackgraywhite256`
- `darkblueoffwhitedarkred256`
- `heatmap256`
- `rgb8bit`

未知の値は既定の色表に倒します。

## NumVizへの依存

描画クラスはGitHubリポジトリ `zawashin/NumViz` で管理し、このリポジトリでは
`zawashin:NumViz:1.0-SNAPSHOT` として依存します。SPHinxで使うのは
`ColorMap`、`NvPainter`、`NvPanel`、`Rgb8bit`、`HeatmapColorMap256`、
`BlueGreenRedColorMap256`、`BlackGrayWhiteColorMap256`、
`DarkBlueOffWhiteDarkRedColorMap256` です。

## 検証

LiveViewerを既定にした後に次を確認しました。

- `mvn compile` が成功すること（26ファイル）。
- 共通クラスは各シミュレーションのパッケージ内にあり、`sph` 直下へ
  共有化していないこと。
- 水柱崩壊、キャビティ流れ、直線MIZ、渦風の自己テストが合格すること。
- 3件の `RenderCheck` がPNGを生成すること。
- `--no-live` の短時間計算が4件とも完走すること。
- 画面を表示できない環境では、通常実行が通知を出して
  LiveViewerなしの計算へ切り替わり、完走すること。
- 水柱崩壊の人工粘性係数0、0.025、0.05、0.1を1.0秒まで比較し、
  既定値0.05では壁貫入安全策の発動が3231回から420回へ減ること。
  既定実行と `--art-visc 0.05` の出力が一致すること。

ウィンドウ表示そのものは、ヘッドレス環境のため未確認です。
描画内容は `RenderCheck` のPNGで確認しています。
