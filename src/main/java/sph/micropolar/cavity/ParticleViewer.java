package sph.micropolar.cavity;

import numviz.NvColorScale;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

import numviz.NvPainter;
import numviz.NvPanel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * ISPHソルバーの出力（particles.csv.gz または particles.csv）を読み込んで
 * 粒子配置を描画するビューワー。描画本体は NumViz の NvPainter（render＋swap、二重 BufferedImage）と
 * NvPanel に置き換えた版である。色は NvColorScale.defaultColorMap()（既定は本人の指定による
 * BlueGreenRedColorMap256（青→シアン→緑→黄→赤）。色表の選択肢は
 * NvColorScale.defaultColorMap() を参照）、
 * 値から添字への
 * 変換は NvColorScale が担う。粒子・壁・輪郭・カラーバー・文字の手順は
 * NumViz に部品が無いため Painter.render() 内で g2 に対して行う。
 * NvPanel は再描画要求を出さないため、フレーム変更時に本クラスが
 * render＋swap＋repaint を行い、NvFrame が無いため JFrame と操作部は
 * 本クラスで作る（いずれも NumViz 外の補い）。
 *
 * <p>使い方:</p>
 * <pre>
 *   java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.micropolar.cavity.ParticleViewer particles.csv.gz
 *   java -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.micropolar.cavity.ParticleViewer --snapshot particles.csv.gz 0.40 snapshot.png
 * </pre>
 * 引数なしの場合はファイル選択ダイアログを開く。
 * --snapshot は指定時刻に最も近いフレームをPNGへ描画する（検証用）。
 */
public class ParticleViewer extends JPanel {

    private static final class Frame {
        double time;
        float[] x, y, vx, vy, p, omega;
    }

    private double tankWidth = 1.0;
    private double tankHeight = 0.5;
    private double dx = 0.01;
    private double rho0 = 1000.0;
    private double pressureMin = 0.0;
    private double pressureMax = -1.0; // 未指定なら rho*g*高さ
    private double viewYMax = -1.0;    // 未指定なら自動
    private final List<float[]> wallPoints = new ArrayList<>(); // {x, y}
    private final List<Frame> frames = new ArrayList<>();
    private int frameIndex = 0;
    private double maxParticleY = 0.0;

    private final Painter painter = new Painter();
    private final NvPanel<Frame> panel = new NvPanel<>(painter);

    public ParticleViewer() {
        setLayout(new BorderLayout());
        add(panel, BorderLayout.CENTER);
        setPreferredSize(new Dimension(1100, 620));
    }

    /** 現在フレームを NumViz の Painter へ描画し、表示を更新する。 */
    private void refresh() {
        painter.setFrame(frames.isEmpty() ? null : frames.get(frameIndex));
        painter.render();
        painter.swap();
        panel.repaint();
    }

    // ================================================================
    // 読み込み（.gz は自動で展開する）
    // ================================================================

    public void load(Path path) throws IOException {
        wallPoints.clear();
        frames.clear();
        frameIndex = 0;
        maxParticleY = 0.0;
        InputStream raw = Files.newInputStream(path);
        InputStream stream = path.getFileName().toString().endsWith(".gz")
                ? new GZIPInputStream(raw) : raw;
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            Frame current = null;
            int row = 0;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("#")) {
                    parseHeader(line);
                    if (line.startsWith("# frame")) {
                        current = new Frame();
                        current.time = parseValue(line, "t=");
                        int count = (int) parseValue(line, "count=");
                        current.x = new float[count];
                        current.y = new float[count];
                        current.vx = new float[count];
                        current.vy = new float[count];
                        current.p = new float[count];
                        current.omega = new float[count];
                        frames.add(current);
                        row = 0;
                    }
                    continue;
                }
                if (line.startsWith("W,")) {
                    String[] parts = line.split(",");
                    wallPoints.add(new float[] {
                        Float.parseFloat(parts[1]), Float.parseFloat(parts[2]) });
                    continue;
                }
                if (current != null && row < current.x.length && !line.isBlank()) {
                    String[] parts = line.split(",");
                    current.x[row] = Float.parseFloat(parts[0]);
                    current.y[row] = Float.parseFloat(parts[1]);
                    current.vx[row] = Float.parseFloat(parts[2]);
                    current.vy[row] = Float.parseFloat(parts[3]);
                    current.p[row] = Float.parseFloat(parts[4]);
                    current.omega[row] = (parts.length > 5)
                            ? Float.parseFloat(parts[5]) : 0.0f;
                    maxParticleY = Math.max(maxParticleY, current.y[row]);
                    row++;
                }
            }
        }
        if (frames.isEmpty()) {
            throw new IOException("フレームが読み込めませんでした: " + path);
        }
        refresh();
    }

    private void parseHeader(String line) {
        if (line.contains("tankWidth=")) {
            tankWidth = parseValue(line, "tankWidth=");
            tankHeight = parseValue(line, "tankHeight=");
            dx = parseValue(line, "dx=");
            rho0 = parseValue(line, "rho0=");
            if (line.contains("pressureMin=")) {
                pressureMin = parseValue(line, "pressureMin=");
                pressureMax = parseValue(line, "pressureMax=");
            }
            if (line.contains("viewYMax=")) {
                viewYMax = parseValue(line, "viewYMax=");
            }
        }
    }

    private static double parseValue(String line, String key) {
        int start = line.indexOf(key);
        if (start < 0) {
            return 0.0;
        }
        start += key.length();
        int end = start;
        while (end < line.length()
                && "-+0123456789.eE".indexOf(line.charAt(end)) >= 0) {
            end++;
        }
        return Double.parseDouble(line.substring(start, end));
    }

    public int frameCount() {
        return frames.size();
    }

    public double frameTime(int index) {
        return frames.get(index).time;
    }

    public void setFrameIndex(int index) {
        frameIndex = Math.max(0, Math.min(index, frames.size() - 1));
        refresh();
    }

    public int getFrameIndex() {
        return frameIndex;
    }

    /** 指定時刻に最も近いフレーム番号。 */
    public int nearestFrame(double time) {
        int best = 0;
        for (int i = 0; i < frames.size(); i++) {
            if (Math.abs(frames.get(i).time - time)
                    < Math.abs(frames.get(best).time - time)) {
                best = i;
            }
        }
        return best;
    }

    // ================================================================
    // 描画
    // ================================================================

    /** NumViz の NvPainter を継承した描画本体。object は表示フレーム。 */
    private final class Painter extends NvPainter<Frame> {
        Painter() {
            super(1100, 620, null, NvColorScale.defaultColorMap());
        }

        void setFrame(Frame frame) {
            this.object = frame;
        }

        @Override
        public void render() {
            clear(g2);
            Frame frame = object;
            if (frame == null) {
                g2.setColor(Color.DARK_GRAY);
                g2.drawString("ファイルが読み込まれていません", 20, 30);
                return;
            }
            // 表示範囲: 水槽に壁粒子分の余白と、上方余白を加える。
            double margin = 4.0 * dx;
            double xMin = -margin;
            double xMax = tankWidth + margin;
            double yMin = -margin;
            double yMax = (viewYMax > 0.0) ? viewYMax
                    : Math.max(tankHeight * 1.45,
                            Math.min(maxParticleY + margin, tankHeight * 2.0));
            scale = Math.min(width / (xMax - xMin), height / (yMax - yMin));
            xOffset = (int) Math.round(
                    (width - scale * (xMax - xMin)) / 2.0 - scale * xMin);
            yOffset = (int) Math.round(
                    (height + scale * (yMax - yMin)) / 2.0 + scale * yMin);

            // 輪郭（左・底・右）
            g2.setColor(colorMap.getBlack());
            int[] bottomLeft = getXY(0.0, 0.0);
            int[] bottomRight = getXY(tankWidth, 0.0);
            int[] topLeft = getXY(0.0, tankHeight);
            int[] topRight = getXY(tankWidth, tankHeight);
            g2.drawLine(bottomLeft[0], bottomLeft[1],
                    bottomRight[0], bottomRight[1]);
            g2.drawLine(bottomLeft[0], bottomLeft[1], topLeft[0], topLeft[1]);
            g2.drawLine(bottomRight[0], bottomRight[1],
                    topRight[0], topRight[1]);

            int diameter = Math.max(3, (int) Math.ceil(scale * dx));
            int radius = diameter / 2;

            // 壁粒子
            g2.setColor(new Color(150, 150, 150));
            for (float[] w : wallPoints) {
                int[] c = getXY(w[0], w[1]);
                g2.fillRect(c[0] - radius, c[1] - radius, diameter, diameter);
            }

            // 流体粒子（圧力で色分け。pressureMin .. 上限を色表で色分け）
            double pMax = (pressureMax > pressureMin)
                        ? pressureMax : rho0 * 9.81 * tankHeight;
            for (int i = 0; i < frame.x.length; i++) {
                int[] c = getXY(frame.x[i], frame.y[i]);
                g2.setColor(NvColorScale.color(colorMap, frame.p[i],
                        pressureMin, pMax));
                g2.fillOval(c[0] - radius, c[1] - radius, diameter, diameter);
            }

            g2.setColor(colorMap.getBlack());
            g2.drawString(String.format(Locale.ROOT,
                    "t = %.2f s  (frame %d / %d)",
                    frame.time, frameIndex + 1, frames.size()), 12, 20);
            g2.drawString(String.format(Locale.ROOT, "pressure: %.0f", pressureMin), 12, height - 28);
            g2.drawString(String.format(Locale.ROOT, "%.0f Pa", pMax),
                    12, height - 12);
            NvColorScale.drawColorBar(g2, colorMap, 110, height - 24, 200, 12);
        }
    }

    // ================================================================
    // JFrame への組み込みと操作部
    // ================================================================

    private static void createAndShow(Path path) throws IOException {
        ParticleViewer viewer = new ParticleViewer();
        viewer.load(path);

        JFrame frame = new JFrame("マイクロポーラISPH 粒子ビューワー (NumViz) - " + path.getFileName());
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setLayout(new BorderLayout());
        frame.add(viewer, BorderLayout.CENTER);

        JPanel controls = new JPanel(new BorderLayout());
        JButton playButton = new JButton("再生");
        JSlider slider = new JSlider(0, viewer.frameCount() - 1, 0);
        JLabel timeLabel = new JLabel("t = 0.00 s");
        JComboBox<String> speedBox = new JComboBox<>(
                new String[] {"0.25x", "0.5x", "1x", "2x", "4x"});
        speedBox.setSelectedItem("1x");
        controls.add(playButton, BorderLayout.WEST);
        controls.add(slider, BorderLayout.CENTER);
        JPanel right = new JPanel();
        right.add(timeLabel);
        right.add(speedBox);
        controls.add(right, BorderLayout.EAST);
        frame.add(controls, BorderLayout.SOUTH);

        double frameInterval = (viewer.frameCount() > 1)
                ? viewer.frameTime(1) - viewer.frameTime(0) : 0.01;
        Timer timer = new Timer(33, null);
        double[] playTime = {0.0};
        long[] lastTick = {0L};
        timer.addActionListener(e -> {
            long now = System.currentTimeMillis();
            double speed = Double.parseDouble(
                    ((String) speedBox.getSelectedItem()).replace("x", ""));
            playTime[0] += (now - lastTick[0]) / 1000.0 * speed;
            lastTick[0] = now;
            int index = viewer.nearestFrame(playTime[0]);
            viewer.setFrameIndex(index);
            slider.setValue(index);
            if (index >= viewer.frameCount() - 1) {
                timer.stop();
                playButton.setText("再生");
            }
        });
        playButton.addActionListener(e -> {
            if (timer.isRunning()) {
                timer.stop();
                playButton.setText("再生");
            } else {
                if (viewer.getFrameIndex() >= viewer.frameCount() - 1) {
                    viewer.setFrameIndex(0);
                    slider.setValue(0);
                }
                playTime[0] = viewer.frameTime(viewer.getFrameIndex());
                lastTick[0] = System.currentTimeMillis();
                timer.start();
                playButton.setText("一時停止");
            }
        });
        slider.addChangeListener(e -> {
            viewer.setFrameIndex(slider.getValue());
            timeLabel.setText(String.format(Locale.ROOT, "t = %.2f s",
                    viewer.frameTime(slider.getValue())));
        });

        frame.pack();
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
    }

    private static void snapshot(Path in, double time, Path out) throws IOException {
        ParticleViewer viewer = new ParticleViewer();
        viewer.load(in);
        viewer.setFrameIndex(viewer.nearestFrame(time));
        // NumViz の saveImageAsPng は frontImage を書くため、
        // refresh() の render＋swap 済みの状態で呼ぶ。
        viewer.painter.saveImageAsPng(out.toString());
        System.out.printf(Locale.ROOT, "snapshot t=%.2f -> %s%n",
                viewer.frameTime(viewer.getFrameIndex()), out);
    }

    public static void main(String[] args) throws IOException {
        if (args.length >= 4 && args[0].equals("--snapshot")) {
            snapshot(Path.of(args[1]), Double.parseDouble(args[2]), Path.of(args[3]));
            return;
        }
        Path path;
        if (args.length >= 1) {
            path = Path.of(args[0]);
        } else {
            JFileChooser chooser = new JFileChooser(new File("."));
            chooser.setDialogTitle("粒子出力ファイルを選択");
            if (chooser.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) {
                return;
            }
            path = chooser.getSelectedFile().toPath();
        }
        SwingUtilities.invokeLater(() -> {
            try {
                createAndShow(path);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
    }
}
