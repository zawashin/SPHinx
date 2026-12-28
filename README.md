# SPHinx

SPHコード3件を、パッケージを分けて1つのMavenプロジェクトにまとめた版です。
描画にはNumVizを利用します。計算エンジン自体は、パッケージ分離前の版から
変更していません。

## 構成

| パッケージ | 内容 | 主な入口 |
|---|---|---|
| `sph.dambreak` | 2次元ISPH水柱崩壊 | `sph.dambreak.IsphDamBreak` |
| `sph.cavity` | 2次元ISPH蓋駆動キャビティ流れ | `sph.cavity.IsphCavityFlow` |
| `sph.miz` | Marginal Ice Zone SPH（直線MIZ・渦風） | `sph.miz.MizSph`、`sph.miz.VortexSph` |
| `numviz` | 3件共通のNumViz描画クラス | — |

`Particle`、`LiveViewer`、`RenderCheck`など同名のクラスがありますが、
所属パッケージが異なるため、完全修飾名は重複しません。以前は各プロジェクトに
同梱されていたNumVizソースも、`src/main/java/numviz/` の1か所に共通化しました。

```text
SPHinx/
├── pom.xml
└── src/main/java/
    ├── numviz/
    └── sph/
        ├── cavity/
        ├── dambreak/
        └── miz/
```

## ビルド

JDK 21を前提とします。

```bash
mvn compile
```

IntelliJ IDEAでは、リポジトリのルートにある `pom.xml` を開いて
Mavenプロジェクトとして読み込んでください。

## 実行例

### 水柱崩壊

```bash
java -cp target/classes sph.dambreak.IsphDamBreak --self-test
java -cp target/classes sph.dambreak.IsphDamBreak --live --out dam-break-particles.csv.gz
java -cp target/classes sph.dambreak.ParticleViewer dam-break-particles.csv.gz
java -cp target/classes sph.dambreak.ParticleViewer --snapshot dam-break-particles.csv.gz 0.40 snapshot.png
```

### キャビティ流れ

```bash
java -cp target/classes sph.cavity.IsphCavityFlow --self-test
java -cp target/classes sph.cavity.IsphCavityFlow --live --out cavity-particles.csv.gz
java -cp target/classes sph.cavity.ParticleViewer cavity-particles.csv.gz
```

### Marginal Ice Zone SPH

```bash
java -cp target/classes sph.miz.MizSph --self-test
java -cp target/classes sph.miz.MizSph --zeta 25 --rheology mohr --eta-max 1e11 --mu-wall 0.3 --live --out-dir results/miz
java -cp target/classes sph.miz.VortexSph --self-test
java -cp target/classes sph.miz.VortexSph --eta-max 1e11 --dt 69 --live --out-dir results/vortex
```

### 描画確認

```bash
java -Djava.awt.headless=true -cp target/classes sph.dambreak.RenderCheck render-check-dam-break.png
java -Djava.awt.headless=true -cp target/classes sph.cavity.RenderCheck render-check-cavity.png
java -Djava.awt.headless=true -cp target/classes sph.miz.RenderCheck render-check-miz.png render-check-vortex.png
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

## NumViz部分の出所

`numviz` パッケージのコア14クラスは、GitHubリポジトリ
`zawashin/NumViz` の複製です。`GrayScale8bit` は `white`／`black` 添字の
逆転を修正した版を使っています。

`HeatmapColorMap`、`HeatmapColorMap256`、`ThreePointColorMap`、
`BlueGreenRedColorMap256`、`BlackGrayWhiteColorMap256`、
`DarkBlueOffWhiteDarkRedColorMap256` は追加した拡張クラスです。

## 検証

パッケージ分離後に次を確認しました。

- `mvn compile` が成功すること。
- 完全修飾名の重複がないこと。
- 水柱崩壊、キャビティ流れ、直線MIZ、渦風の自己テストが合格すること。
- 3件の `RenderCheck` がPNGを生成すること。
- 短時間計算の出力が、パッケージ分離前の版と一致すること。

ウィンドウ表示そのものは、ヘッドレス環境のため未確認です。
描画内容は `RenderCheck` のPNGで確認しています。
