package sph.miz;

import sph.common.CsvMeta;

import sph.common.GaussianKernel;
import sph.common.SphKernel;

import java.awt.GraphicsEnvironment;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import numcore.sph2d.Line;
import numcore.sph2d.Particle;
import numcore.Vector2;

/**
 * Gutfraind &amp; Savage (1997) の直線MIZ（marginal ice zone）問題の
 * 連続体SPH追試。キャビテーティング流体とMohr-Coulomb粘塑性の両方を扱う。
 *
 * <p>支配方程式は論文の式(1)-(6)、SPH離散化は式(12)(17)(21)-(23)、
 * 状態方程式は式(26)、時間積分はVerlet法の式(24)(25)に従う。
 * 応力は圧縮を正とする。ISPHコードからは {@link Vector2}、
 * {@link Particle}、{@link Line}、近傍探索グリッド、スナップショット
 * 受け渡しの仕組みを流用し、圧力ポアソン方程式は使わない
 * （論文のSPHは状態方程式による陽解法である）。</p>
 *
 * <p>論文に未記載のため仮定した量（README参照）:
 * \(\sin\phi=0.4\)（Fig.4・5の解析線から逆算）、
 * \(\tilde h=h/\Delta=0.8\)、Gaussianカーネルの打切り \(3h\)、
 * \(\eta_{\max}\) と壁摩擦係数は感度スイープの対象、
 * 壁反発は作用距離 \(0.5\Delta\) の線形ペナルティ、
 * 初期速度0、初期位置 \((i+0.5)\Delta\)。</p>
 *
 * <p>式(22)第1項の \(\partial W_{ik}/\partial y_k\) は、対称形の
 * 圧力勾配（式(20)）と整合させるため \(\partial W_{ik}/\partial y_i\)
 * の誤植とみなして実装した。</p>
 */
public class MizSph implements Runnable {

    // ---- 論文の条件（p.12649, p.12653） ----
    static final int NX = 16;
    static final int NY = 16;
    static final double DELTA = 10_000.0;          // 初期粒子間隔 [m]
    static final double LX = NX * DELTA;           // MIZ幅 [m]
    static final double LY = NY * DELTA;           // y方向周期長 [m]
    static final double RHO0 = 910.0;              // 氷密度 [kg/m^3]
    static final double H_ICE = 1.0;               // 氷厚 [m]
    static final double F_COR = 1.44e-4;           // コリオリパラメータ [1/s]
    static final double C_A = 0.0126;              // 空気の線形抗力係数 [kg/m^2/s]
    static final double C_W = 0.652;               // 水の線形抗力係数 [kg/m^2/s]
    static final double ALPHA = Math.toRadians(22.5); // 空気の転向角
    static final double BETA = Math.toRadians(22.5);  // 水の転向角
    static final double V_A = 9.3;                 // 地衡風速 [m/s]
    static final double GAMMA_EOS = 190_000.0;     // 状態方程式の gamma [Pa]
    static final double RHO_MAX = 1.2 * RHO0;      // 状態方程式の rho_max

    // ---- 論文未記載のため仮定した量 ----
    static final double SIN_PHI = 0.4;             // Fig.4・5の解析線から逆算
    static final double H_TILDE = 0.8;             // h/Delta（渦問題の値を流用）
    static final double CUTOFF_H = 3.0;            // Gaussian打切り半径 / h
    static final double WALL_D0 = 0.5 * DELTA;     // 壁反発の作用距離 [m]
    static final double WALL_KA = 1.0e-5;          // 壁ペナルティ加速度係数 [1/s^2]
    static final double WALL_VREG = 0.01;          // 壁摩擦の符号正則化速度 [m/s]
    static final int PAIR_REBUILD = 20;            // 近傍ペア再構築間隔 [step]

    /** 描画用スナップショット（ISPHと同じ受け渡し方式）。 */
    public static final class Snapshot {
        public final double time;
        public final double[] x, y, vx, vy, p;
        public final double dx;

        Snapshot(double time, IceParticle[] ps) {
            this.time = time;
            this.dx = DELTA;
            int n = ps.length;
            x = new double[n]; y = new double[n];
            vx = new double[n]; vy = new double[n]; p = new double[n];
            for (int i = 0; i < n; i++) {
                x[i] = ps[i].x.x; y[i] = ps[i].x.y;
                vx[i] = ps[i].v.x; vy[i] = ps[i].v.y; p[i] = ps[i].p;
            }
        }
    }

    public interface SnapshotListener {
        void onSnapshot(Snapshot snapshot);
    }

    /** ライブ表示の制御（ISPHと同じ方式）。speedは実時間1秒当たりの模擬秒数、0は最大速度。 */
    public static final class Control {
        public final AtomicBoolean paused = new AtomicBoolean(false);
        public final AtomicBoolean stopped = new AtomicBoolean(false);
        public volatile double speed = 1800.0;

        void waitIfPaused() {
            while (paused.get() && !stopped.get()) {
                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    // ---- ケース設定 ----
    double zetaDeg = 25.0;
    boolean mohr = true;
    double etaMax = 3.0e10;
    double muWall = 0.3;
    double hours = 38.0;
    double dt = 3.5;
    double hTilde = H_TILDE;
    double wallD0 = WALL_D0;
    double wallKa = WALL_KA;

    // ---- 状態 ----
    private IceParticle[] particles;
    private final Line wallLine = new Line(new Vector2(LX, 0.0), new Vector2(LX, LY));
    private int[] pairI = new int[0];
    private int[] pairJ = new int[0];
    private int pairCount = 0;
    private SnapshotListener listener;
    private final Control control = new Control();

    // ---- 結果 ----
    boolean failed = false;
    String failReason = "";
    double finalTime = 0.0;
    int steps = 0;
    double meanVy = Double.NaN;
    double maxAbsU = Double.NaN;
    double minGap = Double.NaN;
    double maxRho = Double.NaN;
    double maxP = Double.NaN;
    double etaCapFraction = Double.NaN;
    double meanAbsEpsNormalDiff = Double.NaN;
    double meanAbs2EpsXY = Double.NaN;
    double meanSigmaXYRatio = Double.NaN;
    double vyStd = Double.NaN;
    double steadyVyDiffRms = Double.NaN;
    // 列平均プロファイル（初期列番号で平均）
    final double[] profXMean = new double[NX];
    final double[] profVyFinal = new double[NX];
    final double[] profPFinal = new double[NX];
    final double[] profVyMean = new double[NX];   // 最終2時間平均
    final double[] profPMean = new double[NX];
    final double[] profRhoMean = new double[NX];

    public void setSnapshotListener(SnapshotListener listener) {
        this.listener = listener;
    }

    public Control getControl() {
        return control;
    }

    private double smoothingLength() {
        return hTilde * DELTA;
    }

    private double sinPhi() {
        return mohr ? SIN_PHI : 0.0;
    }

    // ---- 構成則・状態方程式・解析解 ----

    /** 状態方程式（26）。rho &lt; rho0 では圧力を0に切り上げる。 */
    static double pressure(double rho) {
        return pressure(rho, GAMMA_EOS);
    }

    /** 状態方程式（26）。gammaはケース依存（MIZ 190 kPa、渦 19 kPa）。 */
    static double pressure(double rho, double gammaEos) {
        if (rho <= RHO0) {
            return 0.0;
        }
        return gammaEos * (rho - RHO0) / (RHO_MAX - rho);
    }

    /**
     * せん断粘性（6）。principalStrainDiff は主ひずみ速度の差
     * \(\dot\epsilon_{\max}-\dot\epsilon_{\min}\ge0\)。
     * この定義で純せん断の \(|\sigma_{xy}|=P\sin\phi\)（式(35)）になる。
     */
    static double viscosity(double p, double principalStrainDiff,
                            double sinPhi, double etaMax) {
        if (sinPhi <= 0.0 || p <= 0.0) {
            return 0.0;
        }
        if (principalStrainDiff <= 0.0) {
            return etaMax;
        }
        return Math.min(p * sinPhi / principalStrainDiff, etaMax);
    }

    /** 解析解（30）の沿岸方向速度 [m/s]。 */
    static double analyticalV(double zetaDeg, double sinPhi) {
        double z = Math.toRadians(zetaDeg);
        double numerator = C_A * V_A
                * (Math.sin(ALPHA + z) - Math.cos(ALPHA + z) * sinPhi);
        double denominator = RHO0 * H_ICE * F_COR * sinPhi
                + C_W * (Math.sin(BETA) * sinPhi + Math.cos(BETA));
        return numerator / denominator;
    }

    /** 解析解（31）の圧力 [Pa]。自由表面 x=0 で P=0。 */
    static double analyticalP(double x, double zetaDeg, double sinPhi) {
        double z = Math.toRadians(zetaDeg);
        double v = analyticalV(zetaDeg, sinPhi);
        double slope = (C_A * V_A * Math.cos(z + ALPHA)
                + (RHO0 * H_ICE * F_COR + C_W * Math.sin(BETA)) * v) / H_ICE;
        return slope * x;
    }

    // ---- 初期化 ----

    private void buildParticles() {
        particles = new IceParticle[NX * NY];
        double h = smoothingLength();
        double volume = DELTA * DELTA;
        double mass = RHO0 * volume; // 単位厚さ当たり [kg/m]。h_ice=1m
        int idx = 0;
        for (int j = 0; j < NY; j++) {
            for (int i = 0; i < NX; i++) {
                IceParticle p = new IceParticle(
                        (i + 0.5) * DELTA, (j + 0.5) * DELTA,
                        mass, volume, h, i, j);
                p.rho = RHO0;
                particles[idx++] = p;
            }
        }
    }

    /** y方向の周期境界を考慮した相対座標の折り返し。 */
    private static double wrapDy(double dy) {
        dy -= LY * Math.rint(dy / LY);
        return dy;
    }

    private static double wrapY(double y) {
        y %= LY;
        if (y < 0.0) {
            y += LY;
        }
        return y;
    }

    /**
     * 近傍ペアの構築。ISPHのセルグリッド探索を流用する。
     * 再構築間隔の間の移動で取りこぼさないよう、打切り半径に
     * 余裕を持たせて集め、力の評価時に正確な打切りを適用する。
     */
    private void buildPairs() {
        double margin = 0.1 * DELTA;
        double searchRadius = CUTOFF_H * smoothingLength() + margin;
        double cell = searchRadius;
        Map<Long, List<Integer>> grid = new HashMap<>();
        for (int i = 0; i < particles.length; i++) {
            long key = cellKey((int) Math.floor(particles[i].x.x / cell),
                    (int) Math.floor(particles[i].x.y / cell));
            grid.computeIfAbsent(key, k -> new ArrayList<>()).add(i);
        }
        List<int[]> pairs = new ArrayList<>();
        double r2max = searchRadius * searchRadius;
        int cellsY = (int) Math.ceil(LY / cell);
        for (int i = 0; i < particles.length; i++) {
            int cx = (int) Math.floor(particles[i].x.x / cell);
            int cy = (int) Math.floor(particles[i].x.y / cell);
            for (int gx = cx - 1; gx <= cx + 1; gx++) {
                for (int gy = cy - 1; gy <= cy + 1; gy++) {
                    // y方向は周期境界。セル番号を折り返して引く。
                    int wy = ((gy % cellsY) + cellsY) % cellsY;
                    List<Integer> bucket = grid.get(cellKey(gx, wy));
                    if (bucket == null) {
                        continue;
                    }
                    for (int j : bucket) {
                        if (j <= i) {
                            continue;
                        }
                        double dx = particles[i].x.x - particles[j].x.x;
                        double dy = wrapDy(particles[i].x.y - particles[j].x.y);
                        if (dx * dx + dy * dy <= r2max) {
                            pairs.add(new int[]{i, j});
                        }
                    }
                }
            }
        }
        pairCount = pairs.size();
        pairI = new int[pairCount];
        pairJ = new int[pairCount];
        for (int k = 0; k < pairCount; k++) {
            pairI[k] = pairs.get(k)[0];
            pairJ[k] = pairs.get(k)[1];
        }
    }

    private static long cellKey(int cx, int cy) {
        return ((long) cx << 32) | (cy & 0xffffffffL);
    }

    // ---- 力・ひずみ速度の評価 ----

    /**
     * 現在の位置・速度・密度から、ひずみ速度（23）、密度変化率（17）、
     * 応力（5)(6）、加速度（21)(22）を評価する。
     */
    private void computeState() {
        double h = smoothingLength();
        double cutoff = CUTOFF_H * h;
        double cutoff2 = cutoff * cutoff;
        SphKernel kernel = new GaussianKernel(h, CUTOFF_H);

        for (IceParticle p : particles) {
            p.epsXX = 0.0; p.epsYY = 0.0; p.epsXY = 0.0;
            p.drhoDt = 0.0;
            p.a.set(0.0, 0.0);
        }

        // 第1パス: ひずみ速度と密度変化率
        for (int k = 0; k < pairCount; k++) {
            IceParticle pi = particles[pairI[k]];
            IceParticle pj = particles[pairJ[k]];
            double dx = pi.x.x - pj.x.x;
            double dy = wrapDy(pi.x.y - pj.x.y);
            double r2 = dx * dx + dy * dy;
            if (r2 > cutoff2 || r2 == 0.0) {
                continue;
            }
            double r = Math.sqrt(r2);
            double dWdx = kernel.gradX(dx, r); // dWik/dx_i
            double dWdy = kernel.gradY(dy, r);
            double du = pj.v.x - pi.v.x;
            double dv = pj.v.y - pi.v.y;
            double fi = pj.m / pj.rho;
            double fj = pi.m / pi.rho;
            // 式(23)。j側は相対速度と勾配の符号が両方反転し、括弧内は同形。
            pi.epsXX += fi * du * dWdx;
            pi.epsYY += fi * dv * dWdy;
            pi.epsXY += 0.5 * fi * (dv * dWdx + du * dWdy);
            pj.epsXX += fj * du * dWdx;
            pj.epsYY += fj * dv * dWdy;
            pj.epsXY += 0.5 * fj * (dv * dWdx + du * dWdy);
            // 式(17)。S = (v_i - v_j) . grad_i W_ik
            double s = -du * dWdx - dv * dWdy;
            pi.drhoDt += pi.rho * fi * s;
            pj.drhoDt += pj.rho * fj * s;
        }

        // 圧力・粘性・応力
        double sinPhi = sinPhi();
        for (IceParticle p : particles) {
            p.p = pressure(p.rho);
            double diff = Math.sqrt(
                    (p.epsXX - p.epsYY) * (p.epsXX - p.epsYY)
                            + 4.0 * p.epsXY * p.epsXY);
            p.eta = viscosity(p.p, diff, sinPhi, etaMax);
            // 式(5): sigma = P I - (2 eta eps - eta tr(eps) I)
            p.sigmaXX = p.p - p.eta * (p.epsXX - p.epsYY);
            p.sigmaYY = p.p + p.eta * (p.epsXX - p.epsYY);
            p.sigmaXY = -2.0 * p.eta * p.epsXY;
        }

        // 第2パス: 応力発散（21)(22）の対称形
        for (int k = 0; k < pairCount; k++) {
            IceParticle pi = particles[pairI[k]];
            IceParticle pj = particles[pairJ[k]];
            double dx = pi.x.x - pj.x.x;
            double dy = wrapDy(pi.x.y - pj.x.y);
            double r2 = dx * dx + dy * dy;
            if (r2 > cutoff2 || r2 == 0.0) {
                continue;
            }
            double r = Math.sqrt(r2);
            double dWdx = kernel.gradX(dx, r);
            double dWdy = kernel.gradY(dy, r);
            double rhoI2 = pi.rho * pi.rho;
            double rhoJ2 = pj.rho * pj.rho;
            double cXX = pi.sigmaXX / rhoI2 + pj.sigmaXX / rhoJ2;
            double cYY = pi.sigmaYY / rhoI2 + pj.sigmaYY / rhoJ2;
            double cXY = pi.sigmaXY / rhoI2 + pj.sigmaXY / rhoJ2;
            double ax = cXX * dWdx + cXY * dWdy;
            double ay = cXY * dWdx + cYY * dWdy;
            pi.a.x -= pj.m * ax;
            pi.a.y -= pj.m * ay;
            pj.a.x += pi.m * ax; // grad_j W = -grad_i W
            pj.a.y += pi.m * ay;
        }

        // 外力: コリオリ、風応力、水応力（式(1)-(3)）、壁反発・壁摩擦
        double zeta = Math.toRadians(zetaDeg);
        double windX = V_A * Math.cos(zeta);
        double windY = V_A * Math.sin(zeta);
        // R_alpha * V_a （転向角だけ回転）
        double tauAx = C_A * (Math.cos(ALPHA) * windX - Math.sin(ALPHA) * windY);
        double tauAy = C_A * (Math.sin(ALPHA) * windX + Math.cos(ALPHA) * windY);
        for (IceParticle p : particles) {
            double denom = p.rho * H_ICE;
            // -f k x v = (f v_y, -f v_x)
            p.a.x += F_COR * p.v.y;
            p.a.y += -F_COR * p.v.x;
            p.a.x += tauAx / denom;
            p.a.y += tauAy / denom;
            // -tau_w/(rho h), tau_w = C_w R_beta v
            p.a.x -= C_W * (Math.cos(BETA) * p.v.x - Math.sin(BETA) * p.v.y) / denom;
            p.a.y -= C_W * (Math.sin(BETA) * p.v.x + Math.cos(BETA) * p.v.y) / denom;
            // 壁（x = LX）: 短距離反発 + Coulomb摩擦（法線力に比例）
            double gap = -wallLine.signedDistance(p.x);
            double penetration = wallD0 - gap;
            if (penetration > 0.0) {
                double normalAccel = wallKa * penetration;
                p.a.x -= normalAccel;
                p.a.y -= muWall * normalAccel * Math.tanh(p.v.y / WALL_VREG);
            }
        }
    }

    // ---- 時間発展 ----

    @Override
    public void run() {
        try {
            runCase();
        } catch (RuntimeException e) {
            failed = true;
            failReason = String.valueOf(e);
        }
    }

    void runCase() {
        buildParticles();
        buildPairs();
        computeState();

        double totalTime = hours * 3600.0;
        int nSteps = (int) Math.round(totalTime / dt);
        double sampleStart = Math.max(0.0, totalTime - 2.0 * 3600.0);
        int sampleEvery = Math.max(1, (int) Math.round(1800.0 / dt)); // 30分ごと
        double[] sumVy = new double[NX];
        double[] sumP = new double[NX];
        double[] sumRho = new double[NX];
        double[] sumX = new double[NX];
        int[] sumCount = new int[NX];
        double[] vyAtSampleStart = null;

        long startNanos = System.nanoTime();
        publish(0.0);
        for (int step = 1; step <= nSteps; step++) {
            if (control.stopped.get()) {
                break;
            }
            control.waitIfPaused();
            // Verlet（24）: 位置と半ステップ速度。密度は式(17)の陽的更新。
            for (IceParticle p : particles) {
                p.x.x += dt * p.v.x + 0.5 * dt * dt * p.a.x;
                p.x.y += dt * p.v.y + 0.5 * dt * dt * p.a.y;
                p.x.y = wrapY(p.x.y);
                p.v.x += 0.5 * dt * p.a.x;   // v_{n+1/2}
                p.v.y += 0.5 * dt * p.a.y;
                p.rho += dt * p.drhoDt;
            }
            if (step % PAIR_REBUILD == 0) {
                buildPairs();
            }
            // a_{n+1} は v_{n+1/2} で評価する（抗力・ひずみ速度の陽的扱い）
            computeState();
            for (IceParticle p : particles) {
                p.v.x += 0.5 * dt * p.a.x;   // 式(25)
                p.v.y += 0.5 * dt * p.a.y;
            }
            double time = step * dt;
            steps = step;
            finalTime = time;

            if (!checkFinite(step)) {
                return;
            }
            if (vyAtSampleStart == null && time >= sampleStart) {
                vyAtSampleStart = columnMeanVy();
            }
            if (time >= sampleStart && step % sampleEvery == 0) {
                for (IceParticle p : particles) {
                    sumVy[p.column] += p.v.y;
                    sumP[p.column] += p.p;
                    sumRho[p.column] += p.rho;
                    sumX[p.column] += p.x.x;
                    sumCount[p.column]++;
                }
            }
            if (listener != null && step % 200 == 0) {
                publish(time);
                pace(time, startNanos);
            }
        }
        publish(finalTime);
        finishProfiles(sumVy, sumP, sumRho, sumX, sumCount, vyAtSampleStart);
    }

    private boolean checkFinite(int step) {
        for (IceParticle p : particles) {
            if (!Double.isFinite(p.x.x) || !Double.isFinite(p.v.x)
                    || !Double.isFinite(p.v.y) || !Double.isFinite(p.rho)) {
                failed = true;
                failReason = "non-finite state at step " + step;
                return false;
            }
            if (p.rho < 0.5 * RHO0 || p.rho > 0.995 * RHO_MAX) {
                failed = true;
                failReason = String.format(Locale.ROOT,
                        "density out of range rho=%.1f at step %d", p.rho, step);
                return false;
            }
        }
        return true;
    }

    private double[] columnMeanVy() {
        double[] sum = new double[NX];
        int[] count = new int[NX];
        for (IceParticle p : particles) {
            sum[p.column] += p.v.y;
            count[p.column]++;
        }
        for (int i = 0; i < NX; i++) {
            sum[i] /= Math.max(1, count[i]);
        }
        return sum;
    }

    private void finishProfiles(double[] sumVy, double[] sumP, double[] sumRho,
                                double[] sumX, int[] sumCount,
                                double[] vyAtSampleStart) {
        double[] vyFinal = columnMeanVy();
        double[] pSum = new double[NX];
        int[] count = new int[NX];
        double vyAll = 0.0;
        maxAbsU = 0.0;
        minGap = Double.POSITIVE_INFINITY;
        maxRho = 0.0;
        maxP = 0.0;
        int capCount = 0;
        int pressCount = 0;
        for (IceParticle p : particles) {
            pSum[p.column] += p.p;
            count[p.column]++;
            vyAll += p.v.y;
            maxAbsU = Math.max(maxAbsU, Math.abs(p.v.x));
            minGap = Math.min(minGap, LX - p.x.x);
            maxRho = Math.max(maxRho, p.rho);
            maxP = Math.max(maxP, p.p);
            if (p.p > 0.0) {
                pressCount++;
                if (mohr && p.eta >= etaMax * (1.0 - 1e-12)) {
                    capCount++;
                }
            }
        }
        meanVy = vyAll / particles.length;
        double varVy = 0.0;
        double sumEpsN = 0.0;
        double sumEpsS = 0.0;
        double sumRatio = 0.0;
        int ratioCount = 0;
        for (IceParticle p : particles) {
            varVy += (p.v.y - meanVy) * (p.v.y - meanVy);
            sumEpsN += Math.abs(p.epsXX - p.epsYY);
            sumEpsS += Math.abs(2.0 * p.epsXY);
            if (mohr && p.p > 1000.0) {
                sumRatio += Math.abs(p.sigmaXY) / (p.p * SIN_PHI);
                ratioCount++;
            }
        }
        vyStd = Math.sqrt(varVy / particles.length);
        meanAbsEpsNormalDiff = sumEpsN / particles.length;
        meanAbs2EpsXY = sumEpsS / particles.length;
        meanSigmaXYRatio = ratioCount > 0 ? sumRatio / ratioCount : Double.NaN;
        etaCapFraction = pressCount > 0 ? (double) capCount / pressCount : 0.0;
        for (int i = 0; i < NX; i++) {
            profVyFinal[i] = vyFinal[i];
            profPFinal[i] = pSum[i] / Math.max(1, count[i]);
            int n = Math.max(1, sumCount[i]);
            profVyMean[i] = sumCount[i] > 0 ? sumVy[i] / n : vyFinal[i];
            profPMean[i] = sumCount[i] > 0 ? sumP[i] / n : profPFinal[i];
            profRhoMean[i] = sumCount[i] > 0 ? sumRho[i] / n : RHO0;
            profXMean[i] = sumCount[i] > 0 ? sumX[i] / n : (i + 0.5) * DELTA;
        }
        if (vyAtSampleStart != null) {
            double s = 0.0;
            for (int i = 0; i < NX; i++) {
                double d = vyFinal[i] - vyAtSampleStart[i];
                s += d * d;
            }
            steadyVyDiffRms = Math.sqrt(s / NX);
        }
    }

    private void publish(double time) {
        if (listener != null) {
            listener.onSnapshot(new Snapshot(time, particles));
        }
    }

    private void pace(double simTime, long startNanos) {
        double speed = control.speed;
        if (speed <= 0.0) {
            return;
        }
        double targetReal = simTime / speed;
        double elapsed = (System.nanoTime() - startNanos) / 1.0e9;
        double sleep = targetReal - elapsed;
        if (sleep > 0.001) {
            try {
                Thread.sleep((long) (sleep * 1000.0));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    // ---- 出力 ----

    String caseName() {
        String rheology = mohr ? "mohr" : "cavitating";
        String eta = mohr ? "_eta" + formatEta(etaMax) : "";
        String mu = String.format(Locale.ROOT, "%.4f", muWall)
                .replaceAll("0+$", "").replaceAll("\\.$", ".0");
        return String.format(Locale.ROOT, "zeta%02.0f_%s%s_mu%s",
                zetaDeg, rheology, eta, mu);
    }

    private static String formatEta(double eta) {
        if (eta == 1.0e10) {
            return "1e10";
        }
        if (eta == 3.0e10) {
            return "3e10";
        }
        if (eta == 1.0e11) {
            return "1e11";
        }
        if (eta == 1.0e12) {
            return "1e12";
        }
        return String.format(Locale.ROOT, "%.3g", eta);
    }

    void writeProfile(Path out) throws IOException {
        double vAnalytical = analyticalV(zetaDeg, sinPhi());
        try (BufferedWriter w = Files.newBufferedWriter(out, StandardCharsets.UTF_8)) {
            CsvMeta.write(w, "solver", "miz");
            CsvMeta.write(w, "case", caseName());
            w.write("column,x_nominal_km,x_mean_km,vy_final_mps,vy_mean_last2h_mps,"
                    + "p_final_pa,p_mean_last2h_pa,rho_mean_kgm3,"
                    + "vy_analytical_mps,p_analytical_pa,vy_norm,p_norm\n");
            for (int i = 0; i < NX; i++) {
                double xNominal = (i + 0.5) * DELTA;
                double pAnalytical = analyticalP(xNominal, zetaDeg, sinPhi());
                w.write(String.format(Locale.ROOT,
                        "%d,%.1f,%.3f,%.6f,%.6f,%.2f,%.2f,%.3f,%.6f,%.2f,%.6f,%.6f%n",
                        i, xNominal / 1000.0, profXMean[i] / 1000.0,
                        profVyFinal[i], profVyMean[i],
                        profPFinal[i], profPMean[i], profRhoMean[i],
                        vAnalytical, pAnalytical,
                        profVyMean[i] / (DELTA * F_COR),
                        profPMean[i] / (DELTA * DELTA * F_COR * F_COR * RHO0)));
            }
        }
    }

    /** 解析解に対するプロファイルのRMS誤差（無次元化した量）。 */
    double[] profileErrors() {
        double vAn = analyticalV(zetaDeg, sinPhi());
        double sv = 0.0;
        double sp = 0.0;
        double svIn = 0.0;
        for (int i = 0; i < NX; i++) {
            double dv = (profVyMean[i] - vAn) / (DELTA * F_COR);
            double dp = (profPMean[i]
                    - analyticalP((i + 0.5) * DELTA, zetaDeg, sinPhi()))
                    / (DELTA * DELTA * F_COR * F_COR * RHO0);
            sv += dv * dv;
            sp += dp * dp;
            if (i < NX - 1) {
                svIn += dv * dv;
            }
        }
        return new double[]{
                Math.sqrt(sv / NX), Math.sqrt(svIn / (NX - 1)), Math.sqrt(sp / NX)};
    }

    String summaryLine() {
        double[] err = profileErrors();
        return String.format(Locale.ROOT,
                "%s status=%s t=%.1fh steps=%d meanVy=%.4f vyAnalytical=%.4f "
                        + "rmsVyNorm=%.4f rmsVyNormInterior=%.4f rmsPNorm=%.3f "
                        + "wallColumnVy=%.4f maxAbsU=%.4f minGap=%.0fm maxRho=%.1f "
                        + "maxP=%.0fPa etaCapFrac=%.3f steadyDiffRms=%.5f "
                        + "vyStd=%.4f |epsXX-epsYY|=%.3g |2epsXY|=%.3g "
                        + "|sigmaXY|/(Psinphi)=%.3f %s",
                caseName(), failed ? "FAILED" : "ok", finalTime / 3600.0, steps,
                meanVy, analyticalV(zetaDeg, sinPhi()), err[0], err[1], err[2],
                profVyMean[NX - 1], maxAbsU, minGap, maxRho, maxP,
                etaCapFraction, steadyVyDiffRms, vyStd,
                meanAbsEpsNormalDiff, meanAbs2EpsXY, meanSigmaXYRatio,
                failed ? failReason : "");
    }

    // ---- スイープ ----

    private static void runSweep(Path outDir, double hours) throws IOException {
        Files.createDirectories(outDir);
        List<MizSph> cases = new ArrayList<>();
        for (double zeta : new double[]{25.0, 65.0}) {
            for (double mu : new double[]{0.0, 0.3}) {
                MizSph cav = new MizSph();
                cav.zetaDeg = zeta;
                cav.mohr = false;
                cav.muWall = mu;
                cav.hours = hours;
                cases.add(cav);
                for (double eta : new double[]{1.0e10, 3.0e10, 1.0e11}) {
                    MizSph m = new MizSph();
                    m.zetaDeg = zeta;
                    m.mohr = true;
                    m.etaMax = eta;
                    m.muWall = mu;
                    m.hours = hours;
                    cases.add(m);
                }
            }
        }
        Path summary = outDir.resolve("summary.csv");
        try (BufferedWriter w = Files.newBufferedWriter(summary, StandardCharsets.UTF_8)) {
            CsvMeta.write(w, "solver", "miz");
            w.write("case,zeta_deg,rheology,eta_max,mu_wall,status,mean_vy_mps,"
                    + "vy_analytical_mps,rms_vy_norm,rms_vy_norm_interior,rms_p_norm,"
                    + "wall_column_vy_mps,max_abs_u_mps,min_gap_m,max_rho,max_p_pa,"
                    + "eta_cap_fraction,steady_diff_rms_mps,runtime_s\n");
            for (MizSph c : cases) {
                long t0 = System.nanoTime();
                c.runCase();
                double runtime = (System.nanoTime() - t0) / 1.0e9;
                System.out.println(c.summaryLine()
                        + String.format(Locale.ROOT, " runtime=%.1fs", runtime));
                c.writeProfile(outDir.resolve("profile_" + c.caseName() + ".csv"));
                double[] err = c.profileErrors();
                w.write(String.format(Locale.ROOT,
                        "%s,%.0f,%s,%.3g,%.4f,%s,%.6f,%.6f,%.6f,%.6f,%.6f,"
                                + "%.6f,%.6f,%.1f,%.2f,%.1f,%.4f,%.6f,%.2f%n",
                        c.caseName(), c.zetaDeg, c.mohr ? "mohr" : "cavitating",
                        c.mohr ? c.etaMax : 0.0, c.muWall,
                        c.failed ? "FAILED" : "ok", c.meanVy,
                        analyticalV(c.zetaDeg, c.sinPhi()), err[0], err[1], err[2],
                        c.profVyMean[NX - 1], c.maxAbsU, c.minGap, c.maxRho,
                        c.maxP, c.etaCapFraction, c.steadyVyDiffRms, runtime));
                w.flush();
            }
        }
        System.out.println("summary: " + summary);
    }

    // ---- 自己テスト ----

    private static void selfTest() {
        // 解析解（30）: Fig.4・5の破線・実線の値
        check("analytical zeta25 cavitating v/(Delta f)",
                analyticalV(25, 0.0) / (DELTA * F_COR), 0.09960, 1e-4);
        check("analytical zeta25 mohr v/(Delta f)",
                analyticalV(25, SIN_PHI) / (DELTA * F_COR), 0.05037, 1e-4);
        check("analytical zeta65 cavitating v/(Delta f)",
                analyticalV(65, 0.0) / (DELTA * F_COR), 0.13496, 1e-4);
        check("analytical zeta65 mohr v/(Delta f)",
                analyticalV(65, SIN_PHI) / (DELTA * F_COR), 0.10586, 1e-4);
        // 状態方程式（26）
        check("EOS P(rho0)", pressure(RHO0), 0.0, 0.0);
        check("EOS P(rho<rho0) clipped", pressure(0.99 * RHO0), 0.0, 0.0);
        if (!(pressure(1.01 * RHO0) > 0.0
                && pressure(1.05 * RHO0) > pressure(1.01 * RHO0))) {
            throw new AssertionError("EOS monotonicity");
        }
        System.out.println("PASS EOS monotonicity");
        // 純せん断: |sigma_xy| = P sin(phi)（式(35)）
        double p = 10_000.0;
        double epsXY = 1.0e-6;
        double eta = viscosity(p, 2.0 * Math.abs(epsXY), SIN_PHI, 1.0e12);
        check("pure shear eta", eta, p * SIN_PHI / (2.0e-6), 1.0);
        check("pure shear |sigma_xy|", Math.abs(-2.0 * eta * epsXY),
                p * SIN_PHI, 1e-6);
        check("cavitating eta", viscosity(p, 1.0e-6, 0.0, 1.0e11), 0.0, 0.0);
        check("eta cap", viscosity(p, 1.0e-9, SIN_PHI, 3.0e10), 3.0e10, 0.0);
        // Gaussianカーネルの規格化（打切り3h内）
        double h = H_TILDE * DELTA;
        double sum = 0.0;
        double d = h / 20.0;
        for (double x = -3 * h; x <= 3 * h; x += d) {
            for (double y = -3 * h; y <= 3 * h; y += d) {
                double r2 = x * x + y * y;
                if (r2 <= 9 * h * h) {
                    sum += new GaussianKernel(h, CUTOFF_H).w(Math.sqrt(r2)) * d * d;
                }
            }
        }
        check("kernel normalization within 3h", sum, 1.0 - Math.exp(-9.0), 2e-3);
        System.out.println("SELF-TEST OK");
    }

    private static void check(String name, double actual, double expected, double tol) {
        if (Math.abs(actual - expected) > tol) {
            throw new AssertionError(name + ": actual=" + actual
                    + " expected=" + expected);
        }
        System.out.printf(Locale.ROOT, "PASS %s = %.6g%n", name, actual);
    }

    // ---- main ----

    public static void main(String[] args) throws IOException {
        MizSph solver = new MizSph();
        Path out = null;
        Path outDir = Path.of("results");
        boolean sweep = false;
        boolean live = true; // LiveViewerを既定で表示する
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--self-test" -> {
                    selfTest();
                    return;
                }
                case "--sweep" -> sweep = true;
                case "--live" -> live = true;
                case "--no-live" -> live = false;
                case "--zeta" -> solver.zetaDeg = Double.parseDouble(args[++i]);
                case "--rheology" -> solver.mohr = switch (args[++i]) {
                    case "mohr" -> true;
                    case "cavitating" -> false;
                    default -> throw new IllegalArgumentException(
                            "rheology must be mohr or cavitating");
                };
                case "--eta-max" -> solver.etaMax = Double.parseDouble(args[++i]);
                case "--mu-wall" -> solver.muWall = Double.parseDouble(args[++i]);
                case "--hours" -> solver.hours = Double.parseDouble(args[++i]);
                case "--dt" -> solver.dt = Double.parseDouble(args[++i]);
                case "--h-tilde" -> solver.hTilde = Double.parseDouble(args[++i]);
                case "--wall-d0" -> solver.wallD0 = Double.parseDouble(args[++i]);
                case "--wall-ka" -> solver.wallKa = Double.parseDouble(args[++i]);
                case "--out" -> out = Path.of(args[++i]);
                case "--out-dir" -> outDir = Path.of(args[++i]);
                default -> throw new IllegalArgumentException("unknown option: " + args[i]);
            }
        }
        if (sweep) {
            runSweep(outDir, solver.hours);
            return;
        }
        if (live && GraphicsEnvironment.isHeadless()) {
            System.err.println("画面を表示できない環境のため、LiveViewerなしで計算します。");
            live = false;
        }
        if (live) {
            LiveViewer.start(solver);
            return;
        }
        long t0 = System.nanoTime();
        solver.runCase();
        double runtime = (System.nanoTime() - t0) / 1.0e9;
        System.out.println(solver.summaryLine()
                + String.format(Locale.ROOT, " runtime=%.1fs", runtime));
        if (out == null) {
            Files.createDirectories(outDir);
            out = outDir.resolve("profile_" + solver.caseName() + ".csv");
        }
        solver.writeProfile(out);
        System.out.println("profile: " + out);
    }
}
