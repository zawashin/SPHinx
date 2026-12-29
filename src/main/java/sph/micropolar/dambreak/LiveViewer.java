package sph.micropolar.dambreak;

import numviz.NvColorScale;

import java.awt.Color;
import java.util.Locale;
import numviz.NvPainter;
import numviz.NvLiveControl;
import numviz.NvLiveWindow;

/**
 * 計算と並列に描画するリアルタイム表示の入口。
 *
 * <p>描画骨格はNumVizの {@link NvLiveWindow}、色変換は
 * {@link NvColorScale} が担う。本クラスはスナップショット固有の
 * Painterと、ソルバー制御への接続だけを持つ。</p>
 */
public final class LiveViewer {

    private LiveViewer() {
    }


    private static final int WIDTH = 1000;
    private static final int HEIGHT = 700;
    private static final double VIEW_X_MIN = -0.05;
    private static final double VIEW_X_MAX = 1.05;
    private static final double VIEW_Y_MIN = -0.05;
    private static final double VIEW_Y_MAX = 1.00; // 飛沫が見える高さまで
    private static final double PRESSURE_SCALE = 4905.0; // rho*g*H [Pa]

    /** NumViz の NvPainter を継承した描画本体。 */
    static final class Painter extends NvPainter<IsphDamBreak.Snapshot> {
        Painter() {
            super(WIDTH, HEIGHT, null, NvColorScale.defaultColorMap());
        }

        void setSnapshot(IsphDamBreak.Snapshot snapshot) {
            this.object = snapshot;
        }

        @Override
        public void render() {
            clear(g2);
            scale = Math.min(width / (VIEW_X_MAX - VIEW_X_MIN),
                    height / (VIEW_Y_MAX - VIEW_Y_MIN));
            xOffset = (int) Math.round(-VIEW_X_MIN * scale
                    + (width - scale * (VIEW_X_MAX - VIEW_X_MIN)) / 2.0);
            yOffset = (int) Math.round(VIEW_Y_MAX * scale
                    + (height - scale * (VIEW_Y_MAX - VIEW_Y_MIN)) / 2.0);

            // 水槽の輪郭
            int[] tankTopLeft = getXY(0.0, 0.5);
            g2.setColor(Color.DARK_GRAY);
            g2.drawRect(tankTopLeft[0], tankTopLeft[1],
                    (int) Math.round(scale), (int) Math.round(0.5 * scale));

            IsphDamBreak.Snapshot snapshot = object;
            if (snapshot == null) {
                g2.setColor(colorMap.getBlack());
                g2.drawString("計算開始待ち", 12, 20);
                return;
            }

            int wallSize = Math.max(2, (int) Math.round(snapshot.dx * scale));
            g2.setColor(new Color(160, 160, 160));
            for (int i = 0; i < snapshot.wallX.length; i++) {
                int[] c = getXY(snapshot.wallX[i], snapshot.wallY[i]);
                g2.fillRect(c[0] - wallSize / 2, c[1] - wallSize / 2,
                        wallSize, wallSize);
            }

            int fluidSize = Math.max(2, (int) Math.round(snapshot.dx * scale));
            for (int i = 0; i < snapshot.x.length; i++) {
                int[] c = getXY(snapshot.x[i], snapshot.y[i]);
                g2.setColor(NvColorScale.color(colorMap, snapshot.p[i],
                        0.0, PRESSURE_SCALE));
                g2.fillOval(c[0] - fluidSize / 2, c[1] - fluidSize / 2,
                        fluidSize, fluidSize);
            }

            g2.setColor(colorMap.getBlack());
            g2.drawString(String.format(Locale.ROOT, "t = %.2f s",
                    snapshot.time), 12, 20);
            // カラーバー（部品は NumViz に無い。色は ColorMap の表を使う）
            g2.drawString("pressure: 0", 12, height - 28);
            g2.drawString(String.format(Locale.ROOT, "%.0f Pa",
                    PRESSURE_SCALE), 12, height - 12);
            NvColorScale.drawColorBar(g2, colorMap, 90, height - 24, 200, 12);
        }
    }

    /** ヘッドレス検証用。スナップショットを PNG へ描画する。 */
    public static void renderSnapshotPng(IsphDamBreak.Snapshot snapshot,
                                         String path) {
        Painter painter = new Painter();
        painter.setSnapshot(snapshot);
        painter.render();
        painter.swap();
        painter.saveImageAsPng(path);
    }

    /**
     * ウィンドウを開き、計算スレッドを開始する。
     * 描画骨格はNumVizの {@link NvLiveWindow} が担う。
     * 計算終了後もウィンドウは開いたままになる。
     */
    public static void start(IsphDamBreak solver) {
        IsphDamBreak.Control control = solver.getControl();
        NvLiveWindow<IsphDamBreak.Snapshot> window = new NvLiveWindow<>(
                "ISPH 水柱崩壊 リアルタイム表示 (NumViz)",
                new Painter(),
                new NvLiveControl() {
                    @Override
                    public void pause() {
                        control.paused.set(true);
                    }

                    @Override
                    public void resume() {
                        control.paused.set(false);
                    }

                    @Override
                    public void stop() {
                        control.stopped.set(true);
                    }

                    @Override
                    public void setSpeed(double speed) {
                        control.speed = speed;
                    }
                },
                snapshot -> String.format(Locale.ROOT, "t = %.2f s", snapshot.time),
                true);
        solver.setSnapshotListener(window::publish);
        window.showWindow();
        new Thread(solver, "calculation").start();
    }
}
