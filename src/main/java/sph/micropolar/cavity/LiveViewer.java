package sph.micropolar.cavity;

import numviz.NvColorScale;

import java.awt.Color;
import java.awt.BasicStroke;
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


    private static final int WIDTH = 760;
    private static final int HEIGHT = 760;
    private static final double VIEW_MIN = -0.08;
    private static final double VIEW_MAX = 1.08;

    /** NumViz の NvPainter を継承した描画本体。 */
    static final class Painter extends NvPainter<IsphCavityFlow.Snapshot> {
        Painter() {
            super(WIDTH, HEIGHT, null, NvColorScale.defaultColorMap());
        }

        void setSnapshot(IsphCavityFlow.Snapshot snapshot) {
            this.object = snapshot;
        }

        @Override
        public void render() {
            clear(g2);
            scale = Math.min(width, height) / (VIEW_MAX - VIEW_MIN);
            xOffset = (int) Math.round(-VIEW_MIN * scale
                    + (width - scale * (VIEW_MAX - VIEW_MIN)) / 2.0);
            yOffset = (int) Math.round(VIEW_MAX * scale
                    + (height - scale * (VIEW_MAX - VIEW_MIN)) / 2.0);

            IsphCavityFlow.Snapshot snapshot = object;
            if (snapshot == null) {
                g2.setColor(colorMap.getBlack());
                g2.drawString("計算開始待ち", 12, 20);
                return;
            }

            int wallSize = Math.max(2, (int) Math.round(snapshot.dx * scale));
            g2.setColor(new Color(170, 170, 170));
            for (int i = 0; i < snapshot.wallX.length; i++) {
                int[] c = getXY(snapshot.wallX[i], snapshot.wallY[i]);
                g2.fillRect(c[0] - wallSize / 2, c[1] - wallSize / 2,
                        wallSize, wallSize);
            }

            int fluidSize = Math.max(2, (int) Math.round(snapshot.dx * scale));
            for (int i = 0; i < snapshot.x.length; i++) {
                int[] c = getXY(snapshot.x[i], snapshot.y[i]);
                double speed = Math.hypot(snapshot.vx[i], snapshot.vy[i]);
                g2.setColor(NvColorScale.color(colorMap, speed,
                        0.0, snapshot.lidSpeed));
                g2.fillOval(c[0] - fluidSize / 2, c[1] - fluidSize / 2,
                        fluidSize, fluidSize);
            }

            // キャビティ輪郭と蓋（上壁）の移動方向
            int[] topLeft = getXY(0.0, 1.0);
            int[] bottomRight = getXY(1.0, 0.0);
            int x0 = topLeft[0];
            int x1 = bottomRight[0];
            int yTop = topLeft[1];
            int yBottom = bottomRight[1];
            g2.setColor(Color.DARK_GRAY);
            g2.setStroke(new BasicStroke(1.5f));
            g2.drawRect(x0, yTop, x1 - x0, yBottom - yTop);
            g2.setStroke(new BasicStroke(4.0f));
            g2.drawLine(x0, yTop, x1, yTop);
            int arrowY = yTop - 14;
            g2.setStroke(new BasicStroke(2.0f));
            g2.drawLine(x0 + 30, arrowY, x1 - 30, arrowY);
            g2.drawLine(x1 - 30, arrowY, x1 - 44, arrowY - 6);
            g2.drawLine(x1 - 30, arrowY, x1 - 44, arrowY + 6);

            g2.setColor(colorMap.getBlack());
            g2.drawString(String.format(Locale.ROOT, "t = %.2f s",
                    snapshot.time), 12, 20);
            g2.drawString("speed: 0", 12, height - 28);
            g2.drawString(String.format(Locale.ROOT, "%.2f m/s",
                    snapshot.lidSpeed), 12, height - 12);
            NvColorScale.drawColorBar(g2, colorMap, 90, height - 24, 200, 12);
        }
    }

    /** ヘッドレス検証用。スナップショットを PNG へ描画する。 */
    public static void renderSnapshotPng(IsphCavityFlow.Snapshot snapshot,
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
    public static void start(IsphCavityFlow solver) {
        IsphCavityFlow.Control control = solver.getControl();
        NvLiveWindow<IsphCavityFlow.Snapshot> window = new NvLiveWindow<>(
                "ISPH キャビティ流れ リアルタイム表示 (NumViz)",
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
