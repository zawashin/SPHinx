# SPHinx

SPHコードを、パッケージを分けて1つのMavenプロジェクトにまとめた版です。
通常流体の水柱崩壊・キャビティ流れ・Marginal Ice Zoneに加え、
線形マイクロポーラ流体のキャビティ流れと水柱崩壊を含みます。
描画にはNumViz、SPH基礎クラスにはNumCoreをMaven依存として利用します。

## 構成

| パッケージ | 内容 | 主な入口 |
|---|---|---|
| `sph.newton.dambreak` | 2次元ISPH水柱崩壊 | `sph.newton.dambreak.IsphDamBreak` |
| `sph.newton.cavity` | 2次元ISPH蓋駆動キャビティ流れ | `sph.newton.cavity.IsphCavityFlow` |
| `sph.common` | 共通部（カーネル、近傍ペア、圧力Poissonソルバー） | - |
| `sph.miz` | Marginal Ice Zone SPH（直線MIZ・渦風） | `sph.miz.MizSph`、`sph.miz.VortexSph` |
| `sph.micropolar` | マイクロポーラ物性値、スピン陰解法、自己検証 | `sph.micropolar.MicropolarSelfTest` |
| `sph.micropolar.cavity` | マイクロポーラ流体の蓋駆動キャビティ流れ | `sph.micropolar.cavity.IsphCavityFlow` |
| `sph.micropolar.dambreak` | マイクロポーラ流体の水柱崩壊 | `sph.micropolar.dambreak.IsphDamBreak` |

SPHinx内の共通部は `sph.common` に置きます。カーネル（`SphKernel` と
その実装）、近傍ペア `NeighborPair`、圧力Poisson方程式の行列組み立てと
共役勾配法 `PressurePoissonSolver` が入ります。圧力計算はNewton流体と
マイクロポーラ流体で共通で、未知数の集合（自由表面・壁の扱い）と右辺の
組み立ては各ソルバー側にあります。Hiblerモデル（`sph.miz`）は圧力を
状態方程式で陽に決めるため、圧力Poissonソルバーは使いません。
SPH基礎クラスはNumCore側に置きます。`Vector2` は `numcore.Vector2`、
`Particle` と `Line` は `numcore.sph2d` です。通常流体、MIZ、
マイクロポーラ流体で共有します。`Particle.omega` はマイクロ回転
（スピン）で、通常流体と壁粒子では0です。
`LiveViewer`、`RenderCheck`など同名の描画クラスは所属パッケージが異なるため、
完全修飾名は重複しません。描画骨格はNumVizの `NvLiveWindow` と
`NvColorScale` を使います。NumCoreとNumVizのソースはこのリポジトリには
同梱せず、NumCoreリポジトリの2モジュール
`zawashin:numcore:1.0-SNAPSHOT` と `zawashin:numviz:1.0-SNAPSHOT` へ
依存します。

```text
SPHinx/
├── pom.xml
└── src/main/java/
    └── sph/
        ├── common/
        ├── newton/
        │   ├── cavity/
        │   └── dambreak/
        ├── miz/
        └── micropolar/
            ├── cavity/
            └── dambreak/
```

## ビルド

JDK 25を前提とします。NumCoreとNumVizはMaven Central等へ公開されて
いないため、先にNumCoreリポジトリのルートで `mvn install` を実行し、
ローカルのMavenリポジトリへ入れてください。

```bash
# NumCoreリポジトリのルートで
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
java -cp target/classes:$HOME/.m2/repository/zawashin/numcore/1.0-SNAPSHOT/numcore-1.0-SNAPSHOT.jar:$HOME/.m2/repository/zawashin/numviz/1.0-SNAPSHOT/numviz-1.0-SNAPSHOT.jar sph.newton.dambreak.IsphDamBreak --self-test
java -cp target/classes:$HOME/.m2/repository/zawashin/numcore/1.0-SNAPSHOT/numcore-1.0-SNAPSHOT.jar:$HOME/.m2/repository/zawashin/numviz/1.0-SNAPSHOT/numviz-1.0-SNAPSHOT.jar sph.newton.dambreak.IsphDamBreak --out dam-break-particles.csv.gz
java -cp target/classes:$HOME/.m2/repository/zawashin/numcore/1.0-SNAPSHOT/numcore-1.0-SNAPSHOT.jar:$HOME/.m2/repository/zawashin/numviz/1.0-SNAPSHOT/numviz-1.0-SNAPSHOT.jar sph.newton.dambreak.ParticleViewer dam-break-particles.csv.gz
java -cp target/classes:$HOME/.m2/repository/zawashin/numcore/1.0-SNAPSHOT/numcore-1.0-SNAPSHOT.jar:$HOME/.m2/repository/zawashin/numviz/1.0-SNAPSHOT/numviz-1.0-SNAPSHOT.jar sph.newton.dambreak.ParticleViewer --snapshot dam-break-particles.csv.gz 0.40 snapshot.png
```

水柱崩壊では、通常流体・マイクロポーラ流体とも、右壁衝突時の圧力スパイク、
壁貫入、過大な飛沫を抑えるため、Monaghan型人工粘性を係数 `0.05` で
既定有効にしています。無効化する場合は `--art-visc 0` を指定してください。
キャビティ流れの人工粘性は既定では無効のままです。

### キャビティ流れ

```bash
java -cp target/classes:$HOME/.m2/repository/zawashin/numcore/1.0-SNAPSHOT/numcore-1.0-SNAPSHOT.jar:$HOME/.m2/repository/zawashin/numviz/1.0-SNAPSHOT/numviz-1.0-SNAPSHOT.jar sph.newton.cavity.IsphCavityFlow --self-test
java -cp target/classes:$HOME/.m2/repository/zawashin/numcore/1.0-SNAPSHOT/numcore-1.0-SNAPSHOT.jar:$HOME/.m2/repository/zawashin/numviz/1.0-SNAPSHOT/numviz-1.0-SNAPSHOT.jar sph.newton.cavity.IsphCavityFlow --out cavity-particles.csv.gz
java -cp target/classes:$HOME/.m2/repository/zawashin/numcore/1.0-SNAPSHOT/numcore-1.0-SNAPSHOT.jar:$HOME/.m2/repository/zawashin/numviz/1.0-SNAPSHOT/numviz-1.0-SNAPSHOT.jar sph.newton.cavity.ParticleViewer cavity-particles.csv.gz
```

### マイクロポーラ流体

線形マイクロポーラ流体として、マイクロ回転（スピン）`omega` を追加した版です。
特性長さは初期粒子間隔 `dx` の1/10を既定とし、`muR = mu`、
`gamma1 = 4 mu muR ell^2 / (mu + muR)`、`I = ell^2 / 10` とします。
壁では `omega = 0`、自由表面では偶応力ゼロの近似、初期条件は `omega = 0` です。
スピン式は後退Eulerで陰的に解きます。出力CSVの流体粒子行は
`x,y,vx,vy,p,omega` です。

```bash
java -cp target/classes:$HOME/.m2/repository/zawashin/numcore/1.0-SNAPSHOT/numcore-1.0-SNAPSHOT.jar:$HOME/.m2/repository/zawashin/numviz/1.0-SNAPSHOT/numviz-1.0-SNAPSHOT.jar sph.micropolar.MicropolarSelfTest
java -cp target/classes:$HOME/.m2/repository/zawashin/numcore/1.0-SNAPSHOT/numcore-1.0-SNAPSHOT.jar:$HOME/.m2/repository/zawashin/numviz/1.0-SNAPSHOT/numviz-1.0-SNAPSHOT.jar sph.micropolar.cavity.IsphCavityFlow --self-test
java -cp target/classes:$HOME/.m2/repository/zawashin/numcore/1.0-SNAPSHOT/numcore-1.0-SNAPSHOT.jar:$HOME/.m2/repository/zawashin/numviz/1.0-SNAPSHOT/numviz-1.0-SNAPSHOT.jar sph.micropolar.dambreak.IsphDamBreak --self-test
java -cp target/classes:$HOME/.m2/repository/zawashin/numcore/1.0-SNAPSHOT/numcore-1.0-SNAPSHOT.jar:$HOME/.m2/repository/zawashin/numviz/1.0-SNAPSHOT/numviz-1.0-SNAPSHOT.jar sph.micropolar.cavity.IsphCavityFlow --out cavity-micropolar.csv.gz
java -cp target/classes:$HOME/.m2/repository/zawashin/numcore/1.0-SNAPSHOT/numcore-1.0-SNAPSHOT.jar:$HOME/.m2/repository/zawashin/numviz/1.0-SNAPSHOT/numviz-1.0-SNAPSHOT.jar sph.micropolar.dambreak.IsphDamBreak --out dam-micropolar.csv.gz
```

特性長さ比は `--ell-ratio`、回転粘性比は `--mu-r-ratio` で変更できます。
`--mu-r-ratio 0` はNewton流体への帰着確認用です。水柱崩壊では `--nu` も
変更できます。`ell = dx / 10` のスピン境界層は現在の粒子間隔では
解像されていない点に注意してください。

### Marginal Ice Zone SPH

```bash
java -cp target/classes:$HOME/.m2/repository/zawashin/numcore/1.0-SNAPSHOT/numcore-1.0-SNAPSHOT.jar:$HOME/.m2/repository/zawashin/numviz/1.0-SNAPSHOT/numviz-1.0-SNAPSHOT.jar sph.miz.MizSph --self-test
java -cp target/classes:$HOME/.m2/repository/zawashin/numcore/1.0-SNAPSHOT/numcore-1.0-SNAPSHOT.jar:$HOME/.m2/repository/zawashin/numviz/1.0-SNAPSHOT/numviz-1.0-SNAPSHOT.jar sph.miz.MizSph --zeta 25 --rheology mohr --eta-max 1e11 --mu-wall 0.3 --out-dir results/miz
java -cp target/classes:$HOME/.m2/repository/zawashin/numcore/1.0-SNAPSHOT/numcore-1.0-SNAPSHOT.jar:$HOME/.m2/repository/zawashin/numviz/1.0-SNAPSHOT/numviz-1.0-SNAPSHOT.jar sph.miz.VortexSph --self-test
java -cp target/classes:$HOME/.m2/repository/zawashin/numcore/1.0-SNAPSHOT/numcore-1.0-SNAPSHOT.jar:$HOME/.m2/repository/zawashin/numviz/1.0-SNAPSHOT/numviz-1.0-SNAPSHOT.jar sph.miz.VortexSph --eta-max 1e11 --dt 69 --out-dir results/vortex
```

### 描画確認

```bash
java -Djava.awt.headless=true -cp target/classes:$HOME/.m2/repository/zawashin/numcore/1.0-SNAPSHOT/numcore-1.0-SNAPSHOT.jar:$HOME/.m2/repository/zawashin/numviz/1.0-SNAPSHOT/numviz-1.0-SNAPSHOT.jar sph.newton.dambreak.RenderCheck render-check-dam-break.png
java -Djava.awt.headless=true -cp target/classes:$HOME/.m2/repository/zawashin/numcore/1.0-SNAPSHOT/numcore-1.0-SNAPSHOT.jar:$HOME/.m2/repository/zawashin/numviz/1.0-SNAPSHOT/numviz-1.0-SNAPSHOT.jar sph.newton.cavity.RenderCheck render-check-cavity.png
java -Djava.awt.headless=true -cp target/classes:$HOME/.m2/repository/zawashin/numcore/1.0-SNAPSHOT/numcore-1.0-SNAPSHOT.jar:$HOME/.m2/repository/zawashin/numviz/1.0-SNAPSHOT/numviz-1.0-SNAPSHOT.jar sph.miz.RenderCheck render-check-miz.png render-check-vortex.png
java -Djava.awt.headless=true -cp target/classes:$HOME/.m2/repository/zawashin/numcore/1.0-SNAPSHOT/numcore-1.0-SNAPSHOT.jar:$HOME/.m2/repository/zawashin/numviz/1.0-SNAPSHOT/numviz-1.0-SNAPSHOT.jar sph.micropolar.cavity.RenderCheck render-check-micropolar-cavity.png
java -Djava.awt.headless=true -cp target/classes:$HOME/.m2/repository/zawashin/numcore/1.0-SNAPSHOT/numcore-1.0-SNAPSHOT.jar:$HOME/.m2/repository/zawashin/numviz/1.0-SNAPSHOT/numviz-1.0-SNAPSHOT.jar sph.micropolar.dambreak.RenderCheck render-check-micropolar-dam-break.png
```

## 色表

既定の色表は `BlueGreenRedColorMap256`
（青→シアン→緑→黄→赤）です。`-Dnumviz.colormap=...` で切り替えられます。

- `bluegreenred256`（既定）
- `blackgraywhite256`
- `darkblueoffwhitedarkred256`
- `heatmap256`

未知の値は既定の色表に倒します。

## NumVizへの依存

描画クラスはGitHubリポジトリ `zawashin/NumViz` で管理し、このリポジトリでは
`zawashin:numviz:1.0-SNAPSHOT` として依存します。SPHinxで使うのは
`ColorMap`、`NvPainter`、`NvPanel`、`HeatmapColorMap256`、
`BlueGreenRedColorMap256`、`BlackGrayWhiteColorMap256`、
`DarkBlueOffWhiteDarkRedColorMap256` です。

## 検証

共通クラス抽出、LiveViewer既定化、水柱崩壊の人工粘性既定化、
マイクロポーラ流体2件の統合後に次を確認しました。

- `mvn compile` が成功すること（33ファイル）。
- 共通クラス `Vector2`、`Particle`、`Line` が `sph` 直下に1件ずつあり、
  各シミュレーションのパッケージ内に重複がないこと。
- 通常流体の水柱崩壊・キャビティ流れ、直線MIZ、渦風、
  `MicropolarSelfTest`、マイクロポーラ流体の水柱崩壊・キャビティ流れの
  自己テストが合格すること。
- `RenderCheck` がPNGを生成すること。
- 通常実行ではLiveViewerが既定で起動し、`--no-live` では画面なしで
  計算できること。画面を表示できない環境では、通知を出して
  LiveViewerなしの計算へ切り替わること。
- 水柱崩壊の人工粘性係数0、0.025、0.05、0.1を1.0秒まで比較し、
  既定値0.05では壁貫入安全策の発動が3231回から420回へ減ること。
  既定実行と `--art-visc 0.05` の出力が一致すること。

ウィンドウ表示そのものは、ヘッドレス環境のため未確認です。
描画内容は `RenderCheck` のPNGで確認しています。
