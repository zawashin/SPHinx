package sph.micropolar.dambreak;

import java.io.BufferedOutputStream;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPOutputStream;
import sph.micropolar.MicropolarParameters;
import sph.micropolar.MicropolarSpinSolver;
import numcore.sph2d.Line;
import numcore.sph2d.Particle;
import numcore.Vector2;
import java.awt.GraphicsEnvironment;

/**
 * 2次元マイクロポーラISPHによる水柱崩壊（ダムブレイク）解析。
 *
 * <p>既定の条件は、水槽 幅1.0m × 高さ0.5m（左・底・右壁、上方開放）、
 * 水柱 幅0.25m × 高さ0.5m、流体粒子 横25個 × 縦50個である。
 * 粒子間隔は dx = 水柱高さ / NY で決まるため、形状を保って規模を
 * 大きくする場合は NX と NY を同じ倍率で増やす（例: 50 × 100）。</p>
 *
 * <p>手法の要点:</p>
 * <ul>
 *   <li>カーネルは2次元キュービックスプライン（M4）、h = 1.2 dx、支持半径 2h。</li>
 *   <li>射影法。重力と物理粘性で中間速度を求め、圧力ポアソン方程式を解いて補正する。
 *       Monaghan型人工粘性は係数0.05で既定有効とし、--art-visc 0 で無効化できる。粒子配置の乱れを抑えるため、自由表面粒子を除く
 *       流体粒子に粒子シフト（Xu et al. 型、係数 D = 0.1）を適用する。</li>
 *   <li>圧力ポアソン方程式の源泉項は、速度発散条件に密度誤差の補正項を
 *       係数 ALPHA で加えた形
 *       ∇²p = (ρ0/Δt)∇·u* − ALPHA (ρ*−ρ0)/Δt²
 *       とする。ρ* は中間速度で移流させた位置での密度である。</li>
 *   <li>ラプラシアンは対称な離散化とし、行列を作らずに
 *       Jacobi前処理付き共役勾配法（マトリクスフリー）で解く。</li>
 *   <li>壁は Line 3本で表し、外側に3層の壁粒子（ダミー粒子）を置く。
 *       圧力ポアソン方程式の未知数は流体粒子のみとし、壁粒子については
 *       法線方向の圧力勾配ゼロ（Neumann条件）として扱う。解いた後に
 *       壁粒子の圧力を流体粒子から静水圧補正付きで外挿し（Adami型）、
 *       圧力勾配の計算に使う。自由表面粒子はカーネル和 γ の不足で
 *       判定し、p = 0 とする。</li>
 *   <li>出力は既定で gzip 圧縮したCSV（particles.csv.gz）。
 *       壁粒子は不動なので冒頭に1回だけ書き、各フレームには
 *       流体粒子の x, y, vx, vy, p, omega を書く。</li>
 * </ul>
 *
 * <p>実行例:</p>
 * <pre>
 *   mvn compile
 *   java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.micropolar.dambreak.IsphDamBreak
 *   java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.micropolar.dambreak.ParticleViewer particles.csv.gz
 *   java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.micropolar.dambreak.IsphDamBreak          (既定で計算しながらリアルタイム描画。画面なしは --no-live)
 * </pre>
 */
public class IsphDamBreak implements Runnable {

    /** 描画スレッドへ渡す不変スナップショット。配列はコピー済みで共有しない。 */
    public static final class Snapshot {
        public final double time;
        public final double[] x;
        public final double[] y;
        public final double[] p;
        public final double[] omega;
        public final double[] wallX;
        public final double[] wallY;
        public final double dx;

        Snapshot(double time, double[] x, double[] y, double[] p, double[] omega,
                 double[] wallX, double[] wallY, double dx) {
            this.time = time;
            this.x = x;
            this.y = y;
            this.p = p;
            this.omega = omega;
            this.wallX = wallX;
            this.wallY = wallY;
            this.dx = dx;
        }
    }

    /** フレームごとにスナップショットを受け取る。計算スレッドから呼ばれる。 */
    public interface SnapshotListener {
        void onSnapshot(Snapshot snapshot);
    }

    /** 描画側から計算を一時停止・停止し、再生速度を指定するための共有制御。 */
    public static final class Control {
        public final AtomicBoolean paused = new AtomicBoolean(false);
        public final AtomicBoolean stopped = new AtomicBoolean(false);
        /** シミュレーション時間 / 実時間。0以下は最大速度。 */
        public volatile double speed = 0.0;

        void waitIfPaused() {
            while (paused.get() && !stopped.get()) {
                try {
                    Thread.sleep(20);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    stopped.set(true);
                }
            }
        }
    }


    // ---- 形状・粒子数（規模を変える場合は NX, NY を同じ倍率で） ----
    static int NX = 25;                 // 水柱の横方向粒子数
    static int NY = 50;                 // 水柱の縦方向粒子数
    static final double TANK_WIDTH = 1.0;   // 水槽幅 [m]
    static final double TANK_HEIGHT = 0.5;  // 水槽高さ [m]
    static final double WATER_HEIGHT = 0.5; // 水柱高さ [m]（幅は NX*dx）

    // ---- 物性・計算条件 ----
    static final double RHO0 = 1000.0;  // 水の密度 [kg/m^3]
    static double NU = 1.0e-6;    // 水の動粘性係数 [m^2/s]
    static final double GRAVITY = 9.81; // 重力加速度 [m/s^2]
    static final double H_FACTOR = 1.2; // h = H_FACTOR * dx
    static final int WALL_LAYERS = 3;   // 壁粒子の層数

    static double END_TIME = 2.0;          // 計算終了時刻 [s]
    static double OUTPUT_INTERVAL = 0.01;  // 出力間隔 [s]
    static double CFL = 0.25;              // Δt = CFL * h / Umax
    static double ALPHA = 0.05;            // 密度誤差補正項の係数
    static double GAMMA_THRESHOLD = 0.97;  // 自由表面判定の γ しきい値
    static boolean CLAMP_PRESSURE = true;  // 負圧を0に切り上げる（引張不安定性の抑制）
    static double SHIFT_COEFF = 0.1;       // 粒子シフト係数 D（0で無効）
    static double ART_VISC = 0.05;         // 人工粘性係数（既定で有効、0で無効）
    static double ELL_RATIO = 0.1;         // 特性長さ ell = ELL_RATIO * dx
    static double MU_R_RATIO = 1.0;        // 回転粘性比 muR / mu（0でNewton流体）
    static final double CG_TOL = 1.0e-6;   // 共役勾配法の相対残差
    static final int CG_MAX_ITER = 2000;

    // ---- 状態 ----
    private final List<Particle> particles = new ArrayList<>();
    private final Line[] lines = new Line[3];
    private int fluidCount;
    private final double dx;
    private final double h;
    private final double waterWidth;
    private final MicropolarParameters micropolar;

    private SnapshotListener snapshotListener;
    private Control control = new Control();
    private Path outputPath = Path.of("particles.csv.gz");
    private boolean plainCsvOutput = false;
    private volatile Throwable runError;

    public void setSnapshotListener(SnapshotListener listener) {
        this.snapshotListener = listener;
    }

    public void setControl(Control control) {
        this.control = control;
    }

    public Control getControl() {
        return control;
    }

    public void setOutput(Path outPath, boolean plainCsv) {
        this.outputPath = outPath;
        this.plainCsvOutput = plainCsv;
    }

    public Throwable getRunError() {
        return runError;
    }

    /** 計算スレッドの本体。別スレッドで実行し、描画はリスナー経由で渡す。 */
    @Override
    public void run() {
        try {
            run(outputPath, plainCsvOutput);
        } catch (Throwable e) {
            runError = e;
            if (!control.stopped.get()) {
                e.printStackTrace();
            }
        }
    }

    private Snapshot makeSnapshot(double time) {
        double[] x = new double[fluidCount];
        double[] y = new double[fluidCount];
        double[] p = new double[fluidCount];
        double[] omega = new double[fluidCount];
        for (int i = 0; i < fluidCount; i++) {
            Particle particle = particles.get(i);
            x[i] = particle.x.x;
            y[i] = particle.x.y;
            p[i] = particle.p;
            omega[i] = particle.omega;
        }
        int wallCount = particles.size() - fluidCount;
        double[] wallX = new double[wallCount];
        double[] wallY = new double[wallCount];
        for (int i = 0; i < wallCount; i++) {
            Particle particle = particles.get(fluidCount + i);
            wallX[i] = particle.x.x;
            wallY[i] = particle.x.y;
        }
        return new Snapshot(time, x, y, p, omega, wallX, wallY, dx);
    }

    private void publishSnapshot(double time) {
        if (snapshotListener != null) {
            snapshotListener.onSnapshot(makeSnapshot(time));
        }
    }

    private long clampCount = 0;
    private int lastCgIterations = 0;
    private double lastCgResidual = 0.0;

    /** 近傍ペア。dx, dy は x_i - x_j、grad は ∇_i W_ij。 */
    private static final class Pair {
        int i, j;
        double dx, dy;
        double gradX, gradY;
        double w; // W_ij
        double k; // ラプラシアン係数 K_ij (>= 0)
    }

    public IsphDamBreak() {
        this.dx = WATER_HEIGHT / NY;
        this.h = H_FACTOR * dx;
        this.waterWidth = NX * dx;
        this.micropolar = MicropolarParameters.from(dx, RHO0, NU, ELL_RATIO, MU_R_RATIO);
        buildParticles();
    }

    // ================================================================
    // 初期配置
    // ================================================================

    private void buildParticles() {
        double vol = dx * dx;
        double mass = RHO0 * vol;

        for (int j = 0; j < NY; j++) {
            for (int i = 0; i < NX; i++) {
                particles.add(new Particle((i + 0.5) * dx, (j + 0.5) * dx,
                        mass, vol, h, false));
            }
        }
        fluidCount = particles.size();

        // 法線 (a,b) が外向きになるよう端点の順序を選ぶ。
        lines[0] = new Line(new Vector2(0.0, 0.0), new Vector2(TANK_WIDTH, 0.0)); // 底
        lines[1] = new Line(new Vector2(0.0, TANK_HEIGHT), new Vector2(0.0, 0.0)); // 左
        lines[2] = new Line(new Vector2(TANK_WIDTH, 0.0),
                new Vector2(TANK_WIDTH, TANK_HEIGHT));                              // 右

        // 線分方向の配置範囲 [sMin, sMax]。隅部を覆うため端部を延長するが、
        // 側壁の上端より上へは延長しない（上方開放のため）。
        double[][] sRange = {
            {-2.5 * dx, TANK_WIDTH + 2.5 * dx},   // 底: 左右へ延長
            {0.5 * dx, TANK_HEIGHT + 2.5 * dx},   // 左: 下へ延長（方向は下向き）
            {-2.5 * dx, TANK_HEIGHT - 0.5 * dx},  // 右: 下へ延長
        };

        Map<Long, Particle> wallByPosition = new HashMap<>();
        for (int li = 0; li < lines.length; li++) {
            Line line = lines[li];
            double dirX = line.node[1].x - line.node[0].x;
            double dirY = line.node[1].y - line.node[0].y;
            double len = Math.hypot(dirX, dirY);
            dirX /= len;
            dirY /= len;
            List<Particle> own = new ArrayList<>();
            for (int layer = 0; layer < WALL_LAYERS; layer++) {
                double offset = (layer + 0.5) * dx; // 外向き法線方向
                for (double s = sRange[li][0]; s <= sRange[li][1] + 1.0e-9; s += dx) {
                    double px = line.node[0].x + dirX * s + line.a * offset;
                    double py = line.node[0].y + dirY * s + line.b * offset;
                    // 中心は半整数倍の格子点にあるため、2/dx 倍して整数化し重複を除く。
                    long key = ((long) Math.round(px / dx * 2.0) << 32)
                            | (Math.round(py / dx * 2.0) & 0xffffffffL);
                    Particle p = wallByPosition.get(key);
                    if (p == null) {
                        p = new Particle(px, py, mass, vol, h, true);
                        wallByPosition.put(key, p);
                        particles.add(p);
                    }
                    if (!own.contains(p)) {
                        own.add(p);
                    }
                }
            }
            line.wall = own.toArray(new Particle[0]);
        }
    }

    // ================================================================
    // キュービックスプライン（2次元、σ = 10/(7π)）
    // ================================================================

    private double kernelW(double r) {
        double q = r / h;
        if (q >= 2.0) {
            return 0.0;
        }
        double sigma = 10.0 / (7.0 * Math.PI) / (h * h);
        if (q < 1.0) {
            return sigma * (1.0 - 1.5 * q * q + 0.75 * q * q * q);
        }
        double t = 2.0 - q;
        return sigma * 0.25 * t * t * t;
    }

    /** dW/dr を返す。 */
    private double kernelDWdr(double r) {
        double q = r / h;
        if (q >= 2.0 || r == 0.0) {
            return 0.0;
        }
        double sigma = 10.0 / (7.0 * Math.PI) / (h * h * h);
        if (q < 1.0) {
            return sigma * (-3.0 * q + 2.25 * q * q);
        }
        double t = 2.0 - q;
        return sigma * (-0.75 * t * t);
    }

    // ================================================================
    // 近傍探索（格子ハッシュ、セル幅 2h）
    // ================================================================

    private List<Pair> buildPairs(double[] px, double[] py) {
        int n = particles.size();
        double cell = 2.0 * h;
        Map<Long, List<Integer>> grid = new HashMap<>();
        for (int i = 0; i < n; i++) {
            long key = cellKey((int) Math.floor(px[i] / cell),
                    (int) Math.floor(py[i] / cell));
            grid.computeIfAbsent(key, k -> new ArrayList<>()).add(i);
        }

        List<Pair> pairs = new ArrayList<>();
        double support2 = cell * cell;
        double eta2 = 0.01 * h * h;
        double vol = dx * dx;
        for (int i = 0; i < n; i++) {
            int cx = (int) Math.floor(px[i] / cell);
            int cy = (int) Math.floor(py[i] / cell);
            for (int gx = cx - 1; gx <= cx + 1; gx++) {
                for (int gy = cy - 1; gy <= cy + 1; gy++) {
                    List<Integer> bucket = grid.get(cellKey(gx, gy));
                    if (bucket == null) {
                        continue;
                    }
                    for (int j : bucket) {
                        if (j <= i) {
                            continue;
                        }
                        double ddx = px[i] - px[j];
                        double ddy = py[i] - py[j];
                        double r2 = ddx * ddx + ddy * ddy;
                        if (r2 >= support2 || r2 == 0.0) {
                            continue;
                        }
                        double r = Math.sqrt(r2);
                        double dwdr = kernelDWdr(r);
                        Pair pair = new Pair();
                        pair.i = i;
                        pair.j = j;
                        pair.dx = ddx;
                        pair.dy = ddy;
                        pair.gradX = dwdr * ddx / r;
                        pair.gradY = dwdr * ddy / r;
                        pair.w = kernelW(r);
                        // -∇²p_i ≒ Σ_j K_ij (p_i - p_j),
                        // K_ij = -2 Vol (r_ij·∇W_ij) / (|r_ij|² + η²) >= 0
                        // （K_ij >= 0 のこの形は負のラプラシアンであり、正定値になる）
                        pair.k = -2.0 * vol * (ddx * pair.gradX + ddy * pair.gradY)
                                / (r2 + eta2);
                        pairs.add(pair);
                    }
                }
            }
        }
        return pairs;
    }

    private static long cellKey(int cx, int cy) {
        return ((long) (cx + 512) << 32) | ((cy + 512) & 0xffffffffL);
    }

    // ================================================================
    // 1ステップ
    // ================================================================

    private void step(double dt) {
        int n = particles.size();
        double vol = dx * dx;
        double[] px = new double[n];
        double[] py = new double[n];
        for (int i = 0; i < n; i++) {
            px[i] = particles.get(i).x.x;
            py[i] = particles.get(i).x.y;
        }
        List<Pair> pairs = buildPairs(px, py);

        // カーネル和 γ_i = Σ_j Vol_j W_ij（自己項を含む）と密度
        double[] gamma = new double[n];
        double selfW = vol * kernelW(0.0);
        for (int i = 0; i < n; i++) {
            gamma[i] = selfW;
        }
        for (Pair pair : pairs) {
            gamma[pair.i] += vol * pair.w;
            gamma[pair.j] += vol * pair.w;
        }
        boolean[] freeSurface = new boolean[n];
        for (int i = 0; i < n; i++) {
            Particle p = particles.get(i);
            p.rho = RHO0 * gamma[i];
            freeSurface[i] = !p.wall && gamma[i] < GAMMA_THRESHOLD;
        }


        // ---- マイクロポーラ項 ----
        // 渦度 zeta = dv_y/dx - dv_x/dy を差分型で求め、スピン式を陰的に解く。
        // その後 s = 2 omega - zeta の勾配から
        // (muR/rho) curl s = (muR/rho) (ds/dy, -ds/dx) を中間速度へ加える。
        double[] vorticity = new double[n];
        for (Pair pair : pairs) {
            Particle pi = particles.get(pair.i);
            Particle pj = particles.get(pair.j);
            double term = vol * ((pj.v.y - pi.v.y) * pair.gradX
                    - (pj.v.x - pi.v.x) * pair.gradY);
            vorticity[pair.i] += term / Math.max(gamma[pair.i], 0.5);
            vorticity[pair.j] += term / Math.max(gamma[pair.j], 0.5);
        }
        int[] pairI = new int[pairs.size()];
        int[] pairJ = new int[pairs.size()];
        double[] pairK = new double[pairs.size()];
        boolean[] wall = new boolean[n];
        double[] omegaAll = new double[n];
        for (int i = 0; i < n; i++) {
            wall[i] = particles.get(i).wall;
            omegaAll[i] = wall[i] ? 0.0 : particles.get(i).omega;
        }
        for (int index = 0; index < pairs.size(); index++) {
            Pair pair = pairs.get(index);
            pairI[index] = pair.i;
            pairJ[index] = pair.j;
            pairK[index] = pair.k;
        }
        double[] omegaNew = MicropolarSpinSolver.solve(
                fluidCount, pairI, pairJ, pairK, wall, omegaAll, vorticity,
                dt, RHO0, micropolar);
        for (int i = 0; i < fluidCount; i++) {
            particles.get(i).omega = omegaNew[i];
            omegaAll[i] = omegaNew[i];
        }
        double[] relativeSpin = new double[n];
        for (int i = 0; i < n; i++) {
            relativeSpin[i] = 2.0 * omegaAll[i] - vorticity[i];
        }
        double[] gradSX = new double[n];
        double[] gradSY = new double[n];
        for (Pair pair : pairs) {
            double ds = relativeSpin[pair.j] - relativeSpin[pair.i];
            double termX = vol * ds * pair.gradX;
            double termY = vol * ds * pair.gradY;
            gradSX[pair.i] += termX / Math.max(gamma[pair.i], 0.5);
            gradSY[pair.i] += termY / Math.max(gamma[pair.i], 0.5);
            gradSX[pair.j] += termX / Math.max(gamma[pair.j], 0.5);
            gradSY[pair.j] += termY / Math.max(gamma[pair.j], 0.5);
        }
        double[] microAccX = new double[n];
        double[] microAccY = new double[n];
        double microCoeff = micropolar.muR / RHO0;
        for (int i = 0; i < fluidCount; i++) {
            microAccX[i] = microCoeff * gradSY[i];
            microAccY[i] = -microCoeff * gradSX[i];
        }

        // 中間速度 u*: 重力 + 物理粘性 + マイクロポーラ結合。人工粘性は既定で無効。
        double[] vsX = new double[n];
        double[] vsY = new double[n];
        double[] viscX = new double[n];
        double[] viscY = new double[n];
        double eta2 = 0.01 * h * h;
        for (Pair pair : pairs) {
            Particle pi = particles.get(pair.i);
            Particle pj = particles.get(pair.j);
            double dvx = pi.v.x - pj.v.x;
            double dvy = pi.v.y - pj.v.y;
            double r2 = pair.dx * pair.dx + pair.dy * pair.dy;
            // 粘性項はラプラシアン型離散化
            //   nu * 2 Σ_j Vol_j (v_i - v_j) (r_ij·∇W_ij) / (|r_ij|² + η²)
            // を使う（2026-12-26、キャビティ流れの検証で旧式が厳密値の
            // 約20%しか与えないことが分かり差し替えた。水では影響は小さい）。
            double coeff = 2.0 * NU * vol
                    * (pair.dx * pair.gradX + pair.dy * pair.gradY) / (r2 + eta2);
            if (!pi.wall) {
                viscX[pair.i] += coeff * dvx;
                viscY[pair.i] += coeff * dvy;
            }
            if (!pj.wall) {
                viscX[pair.j] -= coeff * dvx;
                viscY[pair.j] -= coeff * dvy;
            }
            if (ART_VISC > 0.0) {
                // Monaghan型人工粘性（接近するペアのみ）。音速の代わりに
                // sqrt(gH) を速度スケールとして使う。
                double vr = dvx * pair.dx + dvy * pair.dy;
                if (vr < 0.0) {
                    double artCoeff = ART_VISC
                            * Math.sqrt(GRAVITY * WATER_HEIGHT) * h * vol * vr
                            / (r2 + eta2);
                    if (!pi.wall) {
                        viscX[pair.i] += artCoeff * pair.gradX;
                        viscY[pair.i] += artCoeff * pair.gradY;
                    }
                    if (!pj.wall) {
                        viscX[pair.j] -= artCoeff * pair.gradX;
                        viscY[pair.j] -= artCoeff * pair.gradY;
                    }
                }
            }
        }
        for (int i = 0; i < n; i++) {
            Particle p = particles.get(i);
            if (p.wall) {
                vsX[i] = 0.0;
                vsY[i] = 0.0;
            } else {
                vsX[i] = p.v.x + dt * (viscX[i] + microAccX[i]);
                vsY[i] = p.v.y + dt * (viscY[i] + microAccY[i] - GRAVITY);
            }
        }

        // 中間位置での密度 ρ*
        double[] qx = new double[n];
        double[] qy = new double[n];
        for (int i = 0; i < n; i++) {
            qx[i] = px[i] + dt * vsX[i];
            qy[i] = py[i] + dt * vsY[i];
        }
        double[] gammaStar = new double[n];
        for (int i = 0; i < n; i++) {
            gammaStar[i] = selfW;
        }
        for (Pair pair : buildPairs(qx, qy)) {
            gammaStar[pair.i] += vol * pair.w;
            gammaStar[pair.j] += vol * pair.w;
        }

        // 中間速度の発散 ∇·u*_i = Σ_j Vol_j (u*_j - u*_i)·∇W_ij
        double[] div = new double[n];
        for (Pair pair : pairs) {
            double term = vol * ((vsX[pair.j] - vsX[pair.i]) * pair.gradX
                    + (vsY[pair.j] - vsY[pair.i]) * pair.gradY);
            div[pair.i] += term;
            div[pair.j] += term;
        }

        // 未知数: 自由表面粒子（p=0）を除く流体粒子のみ。
        // unknown = -1 は自由表面、-2 は壁粒子（Neumann条件）。
        int[] unknown = new int[n];
        int m = 0;
        for (int i = 0; i < n; i++) {
            if (particles.get(i).wall) {
                unknown[i] = -2;
            } else if (freeSurface[i]) {
                unknown[i] = -1;
            } else {
                unknown[i] = m++;
            }
        }
        double[] rhs = new double[m];
        double[] diag = new double[m];
        for (Pair pair : pairs) {
            // 壁粒子とのペアは Neumann条件（p_j = p_i）で寄与ゼロ。
            if (unknown[pair.i] >= 0 && unknown[pair.j] != -2) {
                diag[unknown[pair.i]] += pair.k;
            }
            if (unknown[pair.j] >= 0 && unknown[pair.i] != -2) {
                diag[unknown[pair.j]] += pair.k;
            }
        }
        for (int i = 0; i < n; i++) {
            if (unknown[i] == -1) {
                particles.get(i).p = 0.0;
                continue;
            }
            if (unknown[i] < 0) {
                continue;
            }
            {
                // 解く方程式は ∇²p = (ρ0/Δt)∇·u* - ALPHA (ρ*-ρ0)/Δt²。
                // 離散作用素 L p = Σ K_ij (p_i-p_j) は -∇²p の近似なので、
                // 右辺の符号を反転して L p = -（源泉項）として解く。
                double rhoStar = RHO0 * gammaStar[i];
                rhs[unknown[i]] = -RHO0 / dt * div[i]
                        + ALPHA * (rhoStar - RHO0) / (dt * dt);
            }
            if (diag[unknown[i]] == 0.0) {
                diag[unknown[i]] = 1.0;
                rhs[unknown[i]] = 0.0;
            }
        }

        double[] solution = solvePoisson(pairs, unknown, diag, rhs);
        for (int i = 0; i < n; i++) {
            if (unknown[i] >= 0) {
                double p = solution[unknown[i]];
                particles.get(i).p = CLAMP_PRESSURE ? Math.max(0.0, p) : p;
            }
        }
        extrapolateWallPressure(pairs);

        // 圧力勾配による補正。差分型 ∇p_i = Σ_j Vol_j (p_j - p_i) ∇W_ij / γ_i
        double[] accX = new double[n];
        double[] accY = new double[n];
        // 粒子シフト用の濃度勾配 ∇C_i = Σ_j Vol_j ∇W_ij。
        // 壁粒子も含める（含めないと壁近傍で壁方向へシフトしてしまう）。
        double[] gradCX = new double[n];
        double[] gradCY = new double[n];
        for (Pair pair : pairs) {
            double dp = particles.get(pair.j).p - particles.get(pair.i).p;
            double cx = vol * dp * pair.gradX / RHO0;
            double cy = vol * dp * pair.gradY / RHO0;
            accX[pair.i] += cx;
            accY[pair.i] += cy;
            accX[pair.j] += cx;
            accY[pair.j] += cy;
            gradCX[pair.i] += vol * pair.gradX;
            gradCY[pair.i] += vol * pair.gradY;
            gradCX[pair.j] -= vol * pair.gradX;
            gradCY[pair.j] -= vol * pair.gradY;
        }
        for (int i = 0; i < fluidCount; i++) {
            Particle p = particles.get(i);
            double invGamma = 1.0 / Math.max(gamma[i], 0.5);
            p.a.x = -accX[i] * invGamma;
            p.a.y = -accY[i] * invGamma;
            p.v.x = vsX[i] + dt * p.a.x;
            p.v.y = vsY[i] + dt * p.a.y;
        }
        for (int i = 0; i < fluidCount; i++) {
            Particle p = particles.get(i);
            p.x.x += dt * p.v.x;
            p.x.y += dt * p.v.y;
            // 粒子シフト（Xu et al. 型）: δx_i = -D h² ∇C_i。
            // 自由表面粒子は動かさず、移動量は 0.2 dx で制限する。
            if (SHIFT_COEFF > 0.0 && !freeSurface[i]) {
                double shiftX = -SHIFT_COEFF * h * h * gradCX[i];
                double shiftY = -SHIFT_COEFF * h * h * gradCY[i];
                double shiftNorm = Math.hypot(shiftX, shiftY);
                double maxShift = 0.2 * dx;
                if (shiftNorm > maxShift) {
                    shiftX *= maxShift / shiftNorm;
                    shiftY *= maxShift / shiftNorm;
                }
                p.x.x += shiftX;
                p.x.y += shiftY;
            }
            clampToTank(p);
        }
    }

    /**
     * 壁粒子の圧力を近傍の流体粒子から外挿する（Adami型）。
     * p_w = Σ_f [p_f + ρ0 g (y_f - y_w)] W_wf / Σ_f W_wf
     * 流体粒子が近傍に無い壁粒子は p = 0 とする。
     */
    private void extrapolateWallPressure(List<Pair> pairs) {
        int n = particles.size();
        double[] numerator = new double[n];
        double[] denominator = new double[n];
        for (Pair pair : pairs) {
            Particle pi = particles.get(pair.i);
            Particle pj = particles.get(pair.j);
            if (pi.wall && !pj.wall) {
                numerator[pair.i] += (pj.p + RHO0 * GRAVITY * (pj.x.y - pi.x.y))
                        * pair.w;
                denominator[pair.i] += pair.w;
            } else if (pj.wall && !pi.wall) {
                numerator[pair.j] += (pi.p + RHO0 * GRAVITY * (pi.x.y - pj.x.y))
                        * pair.w;
                denominator[pair.j] += pair.w;
            }
        }
        for (int i = fluidCount; i < n; i++) {
            particles.get(i).p = (denominator[i] > 0.0)
                    ? numerator[i] / denominator[i] : 0.0;
        }
    }

    /** 壁への貫入に対する安全策。通常は圧力で防がれ、発動回数を数える。 */
    private void clampToTank(Particle p) {
        double margin = 0.2 * dx;
        if (p.x.x < margin) {
            p.x.x = margin;
            if (p.v.x < 0.0) p.v.x = 0.0;
            clampCount++;
        } else if (p.x.x > TANK_WIDTH - margin) {
            p.x.x = TANK_WIDTH - margin;
            if (p.v.x > 0.0) p.v.x = 0.0;
            clampCount++;
        }
        if (p.x.y < margin) {
            p.x.y = margin;
            if (p.v.y < 0.0) p.v.y = 0.0;
            clampCount++;
        }
    }

    // ================================================================
    // 圧力ポアソン方程式: マトリクスフリー Jacobi前処理付き共役勾配法
    // ================================================================

    private double[] solvePoisson(List<Pair> pairs, int[] unknown,
                                  double[] diag, double[] rhs) {
        int m = rhs.length;
        double[] x = new double[m];
        // 前ステップの圧力を初期値にする。
        for (int i = 0; i < particles.size(); i++) {
            if (unknown[i] >= 0) {
                x[unknown[i]] = particles.get(i).p;
            }
        }
        double[] ax = new double[m];
        applyLaplacian(pairs, unknown, x, ax);
        double[] r = new double[m];
        double[] z = new double[m];
        double[] dir = new double[m];
        double rhsNorm = 0.0;
        double rz = 0.0;
        for (int i = 0; i < m; i++) {
            r[i] = rhs[i] - ax[i];
            z[i] = r[i] / diag[i];
            dir[i] = z[i];
            rhsNorm += rhs[i] * rhs[i];
            rz += r[i] * z[i];
        }
        rhsNorm = Math.sqrt(rhsNorm);
        double tolerance = CG_TOL * Math.max(rhsNorm, 1.0);
        double[] adir = new double[m];
        int iter = 0;
        double residual = norm(r);
        while (residual > tolerance && iter < CG_MAX_ITER) {
            applyLaplacian(pairs, unknown, dir, adir);
            double dad = 0.0;
            for (int i = 0; i < m; i++) {
                dad += dir[i] * adir[i];
            }
            if (dad <= 0.0) {
                break; // 数値的な破綻。ここまでの解を使う。
            }
            double alphaCg = rz / dad;
            double rzNew = 0.0;
            for (int i = 0; i < m; i++) {
                x[i] += alphaCg * dir[i];
                r[i] -= alphaCg * adir[i];
                z[i] = r[i] / diag[i];
                rzNew += r[i] * z[i];
            }
            double beta = rzNew / rz;
            for (int i = 0; i < m; i++) {
                dir[i] = z[i] + beta * dir[i];
            }
            rz = rzNew;
            iter++;
            residual = norm(r);
        }
        lastCgIterations = iter;
        lastCgResidual = (rhsNorm > 0.0) ? residual / rhsNorm : residual;
        return x;
    }

    /**
     * y = L x。L は -∇² の離散化。自由表面粒子（unknown=-1）では p=0、
     * 壁粒子（unknown=-2）とのペアは Neumann条件で寄与ゼロとする。
     */
    private void applyLaplacian(List<Pair> pairs, int[] unknown,
                                double[] x, double[] y) {
        java.util.Arrays.fill(y, 0.0);
        for (Pair pair : pairs) {
            int ui = unknown[pair.i];
            int uj = unknown[pair.j];
            if (ui == -2 || uj == -2) {
                continue;
            }
            double pi = (ui >= 0) ? x[ui] : 0.0;
            double pj = (uj >= 0) ? x[uj] : 0.0;
            if (ui >= 0) {
                y[ui] += pair.k * (pi - pj);
            }
            if (uj >= 0) {
                y[uj] += pair.k * (pj - pi);
            }
        }
    }

    private static double norm(double[] v) {
        double sum = 0.0;
        for (double value : v) {
            sum += value * value;
        }
        return Math.sqrt(sum);
    }

    // ================================================================
    // 実行と出力
    // ================================================================

    private double maxAbsOmega() {
        double max = 0.0;
        for (int i = 0; i < fluidCount; i++) {
            max = Math.max(max, Math.abs(particles.get(i).omega));
        }
        return max;
    }

    private double rmsOmega() {
        double sum = 0.0;
        for (int i = 0; i < fluidCount; i++) {
            double omega = particles.get(i).omega;
            sum += omega * omega;
        }
        return Math.sqrt(sum / fluidCount);
    }

    private void printMicropolarParameters() {
        System.out.printf(Locale.ROOT,
                "micropolar: ell=%.6f m (%.3f dx), mu=%.6g Pa s, muR=%.6g Pa s, "
                        + "gamma1=%.6g Pa s m^2, I=%.6g m^2, spinDiffusion=%.6g m^2/s, "
                        + "spinRelaxation=%.6g 1/s%n",
                micropolar.ell, micropolar.ellRatio, micropolar.mu, micropolar.muR,
                micropolar.gamma1, micropolar.microInertia,
                micropolar.spinDiffusion(RHO0), micropolar.spinRelaxationRate(RHO0));
    }

    private double maxSpeed() {
        double max = 0.0;
        for (int i = 0; i < fluidCount; i++) {
            max = Math.max(max, particles.get(i).v.length());
        }
        return max;
    }

    private void run(Path outPath, boolean plainCsv) throws IOException {
        int wallCount = particles.size() - fluidCount;
        System.out.printf(Locale.ROOT,
                "tank %.2f x %.2f m, water %.3f x %.2f m, NX=%d NY=%d dx=%.4f m h=%.4f m%n",
                TANK_WIDTH, TANK_HEIGHT, waterWidth, WATER_HEIGHT, NX, NY, dx, h);
        System.out.printf(Locale.ROOT, "fluid=%d wall=%d total=%d%n",
                fluidCount, wallCount, particles.size());
        printMicropolarParameters();

        OutputStream raw = new BufferedOutputStream(Files.newOutputStream(outPath));
        OutputStream stream = plainCsv ? raw : new GZIPOutputStream(raw);
        try (BufferedWriter writer = new BufferedWriter(
                new OutputStreamWriter(stream, StandardCharsets.UTF_8))) {
            writer.write("# ISPH dam break\n");
            writer.write(String.format(Locale.ROOT,
                    "# tankWidth=%.6f tankHeight=%.6f dx=%.6f h=%.6f rho0=%.1f%n",
                    TANK_WIDTH, TANK_HEIGHT, dx, h, RHO0));
            writer.write(String.format(Locale.ROOT, "# wallCount=%d fluidCount=%d%n",
                    wallCount, fluidCount));
            writer.write("# wall rows: W,x,y\n");
            for (int i = fluidCount; i < particles.size(); i++) {
                Particle p = particles.get(i);
                writer.write(String.format(Locale.ROOT, "W,%.5f,%.5f%n", p.x.x, p.x.y));
            }
            writer.write("# fluid rows per frame: x,y,vx,vy,p,omega\n");

            int frameCount = (int) Math.round(END_TIME / OUTPUT_INTERVAL);
            writeFrame(writer, 0.0);
            publishSnapshot(0.0);
            long paceStartNanos = System.nanoTime();
            double time = 0.0;
            long totalSteps = 0;
            for (int frame = 1; frame <= frameCount; frame++) {
                control.waitIfPaused();
                if (control.stopped.get()) {
                    System.out.println("stopped by user at t=" + time);
                    return;
                }
                // 出力間隔を整数ステップで割り、出力時刻を正確に合わせる。
                double uMax = maxSpeed();
                if (!(uMax < 50.0)) {
                    throw new IllegalStateException(
                            "速度が発散しました: umax=" + uMax + " at t=" + time);
                }
                double uRef = Math.max(uMax, Math.sqrt(GRAVITY * WATER_HEIGHT));
                double dtCfl = CFL * h / uRef;
                int steps = Math.max(1, (int) Math.ceil(OUTPUT_INTERVAL / dtCfl));
                double dt = OUTPUT_INTERVAL / steps;
                int cgIterSum = 0;
                int cgIterMax = 0;
                int actualSteps = 0;
                for (int s = 0; s < steps; s++) {
                    // フレーム内で速度が急増した場合はサブステップに分割する。
                    double uNow = maxSpeed();
                    if (!(uNow < 50.0)) {
                        throw new IllegalStateException(
                                "速度が発散しました: umax=" + uNow + " at t=" + time);
                    }
                    double dtAllow = CFL * h
                            / Math.max(uNow, Math.sqrt(GRAVITY * WATER_HEIGHT));
                    int subSteps = Math.max(1, (int) Math.ceil(dt / dtAllow));
                    double subDt = dt / subSteps;
                    for (int sub = 0; sub < subSteps; sub++) {
                        step(subDt);
                        actualSteps++;
                        cgIterSum += lastCgIterations;
                        cgIterMax = Math.max(cgIterMax, lastCgIterations);
                    }
                }
                totalSteps += actualSteps;
                steps = actualSteps;
                time = frame * OUTPUT_INTERVAL;
                writeFrame(writer, time);
                publishSnapshot(time);
                pace(time, paceStartNanos);
                if (frame % 10 == 0 || frame == frameCount) {
                    printDiagnostics(time, dt, steps, cgIterSum / (double) steps,
                            cgIterMax);
                }
            }
            System.out.printf(Locale.ROOT,
                    "done: t=%.2f s, steps=%d, clampCount=%d, maxSpeed=%.3f m/s, "
                            + "omegaMax=%.3f rad/s, omegaRms=%.3f rad/s%n",
                    time, totalSteps, clampCount, maxSpeed(), maxAbsOmega(), rmsOmega());
        }
        System.out.printf(Locale.ROOT, "wrote %s (%.2f MB)%n",
                outPath, Files.size(outPath) / 1.0e6);
    }

    /** 再生速度が指定されている場合、実時間が追いつくまで待つ。 */
    private void pace(double simTime, long startNanos) {
        double speed = control.speed;
        if (speed <= 0.0) {
            return;
        }
        long targetNanos = startNanos + (long) (simTime / speed * 1.0e9);
        long waitMillis = (targetNanos - System.nanoTime()) / 1_000_000L;
        while (waitMillis > 0 && !control.stopped.get() && !control.paused.get()) {
            try {
                Thread.sleep(Math.min(waitMillis, 50));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                control.stopped.set(true);
                return;
            }
            waitMillis = (targetNanos - System.nanoTime()) / 1_000_000L;
        }
    }

    private void writeFrame(BufferedWriter writer, double time) throws IOException {
        writer.write(String.format(Locale.ROOT, "# frame t=%.6f count=%d%n",
                time, fluidCount));
        StringBuilder sb = new StringBuilder(fluidCount * 36);
        for (int i = 0; i < fluidCount; i++) {
            Particle p = particles.get(i);
            sb.append(String.format(Locale.ROOT, "%.5f,%.5f,%.3f,%.3f,%.1f,%.5f%n",
                    p.x.x, p.x.y, p.v.x, p.v.y, p.p, p.omega));
        }
        writer.write(sb.toString());
    }

    private void printDiagnostics(double time, double dt, int steps,
                                  double cgIterAvg, int cgIterMax) {
        double front = 0.0;
        double maxY = 0.0;
        double minP = Double.POSITIVE_INFINITY;
        double maxP = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < fluidCount; i++) {
            Particle p = particles.get(i);
            if (p.x.y < 2.0 * dx) {
                front = Math.max(front, p.x.x);
            }
            maxY = Math.max(maxY, p.x.y);
            minP = Math.min(minP, p.p);
            maxP = Math.max(maxP, p.p);
        }
        System.out.printf(Locale.ROOT,
                "t=%.2f dt=%.5f steps/frame=%d umax=%.3f front=%.3f maxY=%.3f "
                        + "p=[%.0f, %.0f] Pa omegaMax=%.3f omegaRms=%.3f "
                        + "cg=%.1f/%d resid=%.2e clamp=%d%n",
                time, dt, steps, maxSpeed(), front, maxY, minP, maxP,
                maxAbsOmega(), rmsOmega(), cgIterAvg, cgIterMax,
                lastCgResidual, clampCount);
    }

    // ================================================================
    // 自己検証と main
    // ================================================================

    /** カーネルの規格化 ∫W dA = 1 と、初期配置内部の γ ≒ 1 を確認する。 */
    private void selfTest() {
        int n = 20000;
        double integral = 0.0;
        double rMax = 2.0 * h;
        for (int i = 0; i < n; i++) {
            double r = (i + 0.5) * rMax / n;
            integral += 2.0 * Math.PI * r * kernelW(r) * (rMax / n);
        }
        // 水柱中央の粒子の γ
        int nAll = particles.size();
        double[] px = new double[nAll];
        double[] py = new double[nAll];
        for (int i = 0; i < nAll; i++) {
            px[i] = particles.get(i).x.x;
            py[i] = particles.get(i).x.y;
        }
        double[] gamma = new double[nAll];
        double vol = dx * dx;
        for (int i = 0; i < nAll; i++) {
            gamma[i] = vol * kernelW(0.0);
        }
        for (Pair pair : buildPairs(px, py)) {
            gamma[pair.i] += vol * pair.w;
            gamma[pair.j] += vol * pair.w;
        }
        int center = (NY / 2) * NX + NX / 2;
        int topCenter = (NY - 1) * NX + NX / 2;
        System.out.printf(Locale.ROOT, "kernel integral = %.6f (exact 1)%n", integral);
        printMicropolarParameters();
        System.out.printf(Locale.ROOT, "gamma interior = %.6f, gamma top layer = %.6f%n",
                gamma[center], gamma[topCenter]);
        System.out.printf(Locale.ROOT, "fluid=%d wall=%d lines: bottom wall=%d left wall=%d right wall=%d%n",
                fluidCount, nAll - fluidCount,
                lines[0].wall.length, lines[1].wall.length, lines[2].wall.length);
    }

    public static void main(String[] args) throws IOException {
        Path outPath = null;
        boolean plainCsv = false;
        boolean selfTestOnly = false;
        boolean live = true; // LiveViewerを既定で表示する
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--nx" -> NX = Integer.parseInt(args[++i]);
                case "--ny" -> NY = Integer.parseInt(args[++i]);
                case "--end" -> END_TIME = Double.parseDouble(args[++i]);
                case "--interval" -> OUTPUT_INTERVAL = Double.parseDouble(args[++i]);
                case "--cfl" -> CFL = Double.parseDouble(args[++i]);
                case "--alpha" -> ALPHA = Double.parseDouble(args[++i]);
                case "--gamma" -> GAMMA_THRESHOLD = Double.parseDouble(args[++i]);
                case "--clamp-pressure" -> CLAMP_PRESSURE = true;
                case "--no-clamp-pressure" -> CLAMP_PRESSURE = false;
                case "--shift" -> SHIFT_COEFF = Double.parseDouble(args[++i]);
                case "--art-visc" -> ART_VISC = Double.parseDouble(args[++i]);
                case "--nu" -> NU = Double.parseDouble(args[++i]);
                case "--ell-ratio" -> ELL_RATIO = Double.parseDouble(args[++i]);
                case "--mu-r-ratio" -> MU_R_RATIO = Double.parseDouble(args[++i]);
                case "--plain-csv" -> plainCsv = true;
                case "--self-test" -> selfTestOnly = true;
                case "--live" -> live = true;
                case "--no-live" -> live = false;
                case "--out" -> outPath = Path.of(args[++i]);
                default -> throw new IllegalArgumentException("不明な引数: " + args[i]);
            }
        }
        IsphDamBreak solver = new IsphDamBreak();
        solver.selfTest();
        if (selfTestOnly) {
            return;
        }
        if (outPath == null) {
            outPath = Path.of(plainCsv ? "particles.csv" : "particles.csv.gz");
        }
        solver.setOutput(outPath, plainCsv);
        if (live && GraphicsEnvironment.isHeadless()) {
            System.err.println("画面を表示できない環境のため、LiveViewerなしで計算します。");
            live = false;
        }
        if (live) {
            LiveViewer.start(solver);
        } else {
            solver.run();
            if (solver.getRunError() instanceof IOException io) {
                throw io;
            } else if (solver.getRunError() != null) {
                throw new IllegalStateException(solver.getRunError());
            }
        }
    }
}
