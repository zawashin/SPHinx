package sph.micropolar.cavity;

import numviz.NvColorScale;

import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;
import numviz.BlackGrayWhiteColorMap256;
import numviz.BlueGreenRedColorMap256;
import numviz.ColorMap;
import numviz.DarkBlueOffWhiteDarkRedColorMap256;
import numviz.HeatmapColorMap256;

/**
 * ヘッドレス検証用。既知の合成スナップショットを NumViz 経由で PNG へ
 * 描画し、値→添字変換の不変条件と、非白ピクセル数を数値で確認する。
 * ウィンドウ表示の確認ではない。
 *
 * <p>使い方: {@code java -Djava.awt.headless=true -cp target/classes:$HOME/.m2/repository/zawashin/NumViz/1.0-SNAPSHOT/NumViz-1.0-SNAPSHOT.jar sph.micropolar.cavity.RenderCheck [出力PNG]}</p>
 */
public class RenderCheck {

    static void checkColorScale() {
        // 既定は本人の指定による BlueGreenRedColorMap256（青→シアン→緑→黄→赤）。
        // -Dnumviz.colormap=... の各選択肢でも期待どおりの色表が
        // 選ばれることを確認する。未知の値は既定に倒す。
        ColorMap map = NvColorScale.defaultColorMap();
        String prop = System.getProperty("numviz.colormap", "");
        String expected;
        if ("blackgraywhite256".equalsIgnoreCase(prop)) {
            expected = "BlackGrayWhiteColorMap256";
        } else if ("darkblueoffwhitedarkred256".equalsIgnoreCase(prop)) {
            expected = "DarkBlueOffWhiteDarkRedColorMap256";
        } else if ("heatmap256".equalsIgnoreCase(prop)) {
            expected = "HeatmapColorMap256";
        } else if ("rgb8bit".equalsIgnoreCase(prop)) {
            expected = "Rgb8bit";
        } else {
            expected = "BlueGreenRedColorMap256";
        }
        if (!map.getClass().getSimpleName().equals(expected)) {
            throw new AssertionError("defaultColorMap: "
                    + map.getClass().getSimpleName() + " != " + expected);
        }
        if (map instanceof BlueGreenRedColorMap256) {
            // 端点（青・赤）と中央付近の緑優位
            if (!map.getColor(0).equals(new java.awt.Color(0x00, 0x00, 0xFF))
                    || !map.getColor(255).equals(
                            new java.awt.Color(0xFF, 0x00, 0x00))) {
                throw new AssertionError("BlueGreenRedColorMap256 endpoints");
            }
            // 途中を明るくした5制御点版: t=0.25付近はシアン寄り、
            // t=0.75付近は黄寄り
            java.awt.Color quarter = map.getColor(64);
            if (!(quarter.getGreen() >= 200 && quarter.getBlue() >= 200
                    && quarter.getRed() < 100)) {
                throw new AssertionError(
                        "BlueGreenRedColorMap256 quarter not cyan-ish: "
                                + quarter);
            }
            java.awt.Color threeQuarter = map.getColor(191);
            if (!(threeQuarter.getRed() >= 200
                    && threeQuarter.getGreen() >= 200
                    && threeQuarter.getBlue() < 100)) {
                throw new AssertionError(
                        "BlueGreenRedColorMap256 three-quarter"
                                + " not yellow-ish: " + threeQuarter);
            }
            for (int idx : new int[] {127, 128}) {
                java.awt.Color c = map.getColor(idx);
                if (!(c.getGreen() > c.getRed()
                        && c.getGreen() > c.getBlue())) {
                    throw new AssertionError(
                            "BlueGreenRedColorMap256 center not green at "
                                    + idx + ": " + c);
                }
            }
        } else if (map instanceof BlackGrayWhiteColorMap256) {
            if (!map.getColor(0).equals(new java.awt.Color(0, 0, 0))
                    || !map.getColor(255).equals(
                            new java.awt.Color(255, 255, 255))) {
                throw new AssertionError(
                        "BlackGrayWhiteColorMap256 endpoints");
            }
            double prevGray = -1.0;
            for (int i = 0; i < map.getNumColors(); i++) {
                java.awt.Color c = map.getColor(i);
                if (c.getRed() != c.getGreen()
                        || c.getGreen() != c.getBlue()) {
                    throw new AssertionError(
                            "BlackGrayWhiteColorMap256 not gray at " + i);
                }
                double gray = 0.299 * c.getRed() + 0.587 * c.getGreen()
                        + 0.114 * c.getBlue();
                if (gray <= prevGray) {
                    throw new AssertionError(
                            "BlackGrayWhiteColorMap256 gray not increasing"
                                    + " at " + i);
                }
                prevGray = gray;
            }
        } else if (map instanceof DarkBlueOffWhiteDarkRedColorMap256) {
            if (!map.getColor(0).equals(new java.awt.Color(0x1F, 0x3A, 0x93))
                    || !map.getColor(255).equals(
                            new java.awt.Color(0xA5, 0x2A, 0x2A))) {
                throw new AssertionError(
                        "DarkBlueOffWhiteDarkRedColorMap256 endpoints");
            }
            // 中央付近はオフホワイトに近く、両端より明るい
            double centerGray = gray601(map.getColor(128));
            if (!(centerGray > gray601(map.getColor(0))
                    && centerGray > gray601(map.getColor(255)))) {
                throw new AssertionError(
                        "DarkBlueOffWhiteDarkRedColorMap256 center not bright");
            }
        } else if (map instanceof HeatmapColorMap256) {
            // 端点とグレースケール単調性（工程3の不変条件の要点）
            if (!map.getColor(0).equals(new java.awt.Color(0x44, 0x01, 0x54))
                    || !map.getColor(255).equals(
                            new java.awt.Color(0xFD, 0xE7, 0x25))) {
                throw new AssertionError("HeatmapColorMap256 endpoints");
            }
            double prevGray = -1.0;
            for (int i = 0; i < map.getNumColors(); i++) {
                java.awt.Color c = map.getColor(i);
                double gray = gray601(c);
                if (gray <= prevGray) {
                    throw new AssertionError(
                            "HeatmapColorMap256 gray not increasing at " + i);
                }
                prevGray = gray;
            }
        }
        int n = map.getNumColors();
        assertEq("index(min)", NvColorScale.index(map, 0.0, 0.0, 100.0), 0);
        assertEq("index(max)", NvColorScale.index(map, 100.0, 0.0, 100.0), n - 1);
        assertEq("index(mid)", NvColorScale.index(map, 50.0, 0.0, 100.0),
                (int) Math.round(0.5 * (n - 1)));
        assertEq("index(below)", NvColorScale.index(map, -5.0, 0.0, 100.0), 0);
        assertEq("index(above)", NvColorScale.index(map, 1.0e9, 0.0, 100.0), n - 1);
        assertEq("index(+inf)", NvColorScale.index(map,
                Double.POSITIVE_INFINITY, 0.0, 100.0), n - 1);
        assertEq("index(-inf)", NvColorScale.index(map,
                Double.NEGATIVE_INFINITY, 0.0, 100.0), 0);
        assertEq("index(NaN)", NvColorScale.index(map, Double.NaN, 0.0, 100.0), -1);
        assertEq("index(max<=min)", NvColorScale.index(map, 5.0, 10.0, 10.0), 0);
        if (!NvColorScale.color(map, Double.NaN, 0.0, 1.0)
                .equals(java.awt.Color.MAGENTA)) {
            throw new AssertionError("NaN color is not magenta");
        }
        System.out.println("NvColorScale checks passed (map="
                + map.getClass().getSimpleName() + ", numColors=" + n + ")");
    }

    static double gray601(java.awt.Color c) {
        return 0.299 * c.getRed() + 0.587 * c.getGreen()
                + 0.114 * c.getBlue();
    }

    static void assertEq(String name, int actual, int expected) {
        if (actual != expected) {
            throw new AssertionError(name + ": " + actual + " != " + expected);
        }
    }

    static void reportPng(String path) throws Exception {
        BufferedImage img = ImageIO.read(new File(path));
        if (img == null) {
            throw new AssertionError("cannot read " + path);
        }
        long nonWhite = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if ((img.getRGB(x, y) & 0xffffff) != 0xffffff) {
                    nonWhite++;
                }
            }
        }
        System.out.printf(java.util.Locale.ROOT,
                "%s: %dx%d nonWhitePixels=%d (%.1f%%)%n", path,
                img.getWidth(), img.getHeight(), nonWhite,
                100.0 * nonWhite / (img.getWidth() * img.getHeight()));
        if (nonWhite == 0) {
            throw new AssertionError("blank image: " + path);
        }
    }

    public static void main(String[] args) throws Exception {
        checkColorScale();
        String out = (args.length > 0) ? args[0] : "render-check.png";
        // 既知配置: 50x50、速度は vx = y（蓋で1 m/s）、vy = 0
        int n = 50;
        double dx = 0.02;
        double[] x = new double[n * n];
        double[] y = new double[n * n];
        double[] vx = new double[n * n];
        double[] vy = new double[n * n];
        double[] omega = new double[n * n];
        int k = 0;
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++, k++) {
                x[k] = (i + 0.5) * dx;
                y[k] = (j + 0.5) * dx;
                vx[k] = y[k];
                omega[k] = -0.5; // vx=y の渦度 -1 に対する omega=zeta/2
            }
        }
        java.util.List<Double> wx = new java.util.ArrayList<>();
        java.util.List<Double> wy = new java.util.ArrayList<>();
        for (double s = -0.01; s <= 1.01; s += dx) {
            wx.add(s); wy.add(-0.01);
            wx.add(s); wy.add(1.01);
            wx.add(-0.01); wy.add(s);
            wx.add(1.01); wy.add(s);
        }
        double[] wallX = wx.stream().mapToDouble(Double::doubleValue).toArray();
        double[] wallY = wy.stream().mapToDouble(Double::doubleValue).toArray();
        IsphCavityFlow.Snapshot snapshot = new IsphCavityFlow.Snapshot(
                0.0, x, y, vx, vy, omega, wallX, wallY, dx, 1.0);
        LiveViewer.renderSnapshotPng(snapshot, out);
        System.out.println("particles=" + x.length + " wall=" + wallX.length);
        reportPng(out);
    }
}
