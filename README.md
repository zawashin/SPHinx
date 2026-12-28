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

### 水柱崩壊

```bash
java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.dambreak.IsphDamBreak --self-test
java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.dambreak.IsphDamBreak --live --out dam-break-particles.csv.gz
java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.dambreak.ParticleViewer dam-break-particles.csv.gz
java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.dambreak.ParticleViewer --snapshot dam-break-particles.csv.gz 0.40 snapshot.png
```

### キャビティ流れ

```bash
java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.cavity.IsphCavityFlow --self-test
java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.cavity.IsphCavityFlow --live --out cavity-particles.csv.gz
java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.cavity.ParticleViewer cavity-particles.csv.gz
```

### Marginal Ice Zone SPH

```bash
java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.miz.MizSph --self-test
java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.miz.MizSph --zeta 25 --rheology mohr --eta-max 1e11 --mu-wall 0.3 --live --out-dir results/miz
java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.miz.VortexSph --self-test
java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.miz.VortexSph --eta-max 1e11 --dt 69 --live --out-dir results/vortex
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

パッケージ分離後に次を確認しました。

- `mvn compile` が成功すること。
- 完全修飾名の重複がないこと。
- 水柱崩壊、キャビティ流れ、直線MIZ、渦風の自己テストが合格すること。
- 3件の `RenderCheck` がPNGを生成すること。
- 短時間計算の出力が、パッケージ分離前の版と一致すること。

ウィンドウ表示そのものは、ヘッドレス環境のため未確認です。
描画内容は `RenderCheck` のPNGで確認しています。
