package numviz;

import java.awt.Color;

/**
 * ヒートマップ用の順序型（sequential）カラーマップの基底クラス。
 * 具体クラスは {@link HeatmapColorMap8}、{@link HeatmapColorMap16}、
 * {@link HeatmapColorMap256} で、末尾の数字は段階数である
 * （{@code Rgb8bit} のようなビット数ではない）。
 *
 * <p>配色は viridis 系の制御点10点を OKLab 色空間で補間して作る。
 * 制御点は暗い紫 {@code #440154} から黄 {@code #FDE725} までで、
 * 明度が単調に増える。補間は制御点列の OKLab 弧長に対して等間隔に
 * サンプルするので、隣り合う色の知覚差（OKLab 距離）がほぼ均一になる。
 * 8ビット量子化で重複や明度の微小な逆転が生じた箇所だけ、緑成分を
 * +1 ずつ増やして相対輝度とグレースケール値の狭義単調性を回復する
 * （補正回数は {@link #getQuantizationRepairCount()} で確認できる。
 * 8・16段階では0回、256段階では6回・最大+1である）。</p>
 *
 * <p>表の作りは既存クラス（{@code RgbNbit} 等）の慣行に合わせる。
 * {@code colors} は {@code numColors + 2} 長で、有効添字は
 * {@code 0..numColors-1}、末尾2枠（添字 {@code numColors}、
 * {@code numColors + 1}）が白・黒である。したがって
 * {@link #getWhite()} は白、{@link #getBlack()} は黒を返す
 * （{@code GrayScale8bit} の白黒逆転は真似していない）。
 * 範囲外添字の扱いは基底クラスどおりで、{@code getColor(-1)} や
 * {@code getColor(numColors + 2)} は
 * {@link ArrayIndexOutOfBoundsException} になる。</p>
 *
 * <p>{@code blue} / {@code green} / {@code red} 添字は、表の中で
 * それぞれ青・緑・赤成分が他2成分に対して最も優位な色の添字である。
 * 順序型マップには純赤や純緑が含まれないため、{@link #getRed()} は
 * 赤そのものではなく赤成分が最も優位な末尾の黄を返す。純色が必要な
 * 場合は {@code Color.RED} 等を直接使うこと。</p>
 *
 * <p>値から色を引く API は基底クラスに無いため本クラスにも付けていない。
 * 値→添字変換（正規化、範囲外・±Infinity の切り取り、NaN の扱い）は
 * 描画側で行う。工程2の {@code NvColorScale} がその実装例である。</p>
 */
public abstract class HeatmapColorMap extends ColorMap {

    /** viridis 系の制御点（sRGB）。暗い紫から黄へ明度が単調に増える。 */
    private static final int[][] CONTROL_POINTS = {
        {0x44, 0x01, 0x54},
        {0x48, 0x28, 0x78},
        {0x3F, 0x47, 0x88},
        {0x31, 0x68, 0x8E},
        {0x26, 0x82, 0x8E},
        {0x1F, 0x9E, 0x89},
        {0x35, 0xB7, 0x79},
        {0x6E, 0xCE, 0x58},
        {0xB5, 0xDE, 0x2B},
        {0xFD, 0xE7, 0x25},
    };

    /** 8ビット量子化の補正で成分を +1 した総回数。 */
    private final int quantizationRepairCount;

    /**
     * @param numColors 段階数。2以上であること
     */
    protected HeatmapColorMap(int numColors) {
        if (numColors < 2) {
            throw new IllegalArgumentException(
                    "numColors must be >= 2: " + numColors);
        }
        this.numColors = numColors;
        colors = new Color[numColors + 2];
        white = numColors;
        black = numColors + 1;

        int[][] rgb = sampleByArcLength(numColors);
        quantizationRepairCount = repairQuantization(rgb);
        for (int i = 0; i < numColors; i++) {
            colors[i] = new Color(rgb[i][0], rgb[i][1], rgb[i][2]);
        }
        colors[white] = new Color(255, 255, 255);
        colors[black] = new Color(0, 0, 0);

        blue = mostDominant(rgb, 2);
        green = mostDominant(rgb, 1);
        red = mostDominant(rgb, 0);
    }

    /** 8ビット量子化の補正で成分を +1 した総回数。 */
    public int getQuantizationRepairCount() {
        return quantizationRepairCount;
    }

    /** 制御点列の OKLab 弧長に対して等間隔に n 色をサンプルする。 */
    private static int[][] sampleByArcLength(int n) {
        int m = CONTROL_POINTS.length;
        double[][] lab = new double[m][];
        for (int i = 0; i < m; i++) {
            lab[i] = srgbToOklab(CONTROL_POINTS[i]);
        }
        double[] cumulative = new double[m];
        for (int i = 1; i < m; i++) {
            cumulative[i] = cumulative[i - 1] + distance(lab[i - 1], lab[i]);
        }
        double total = cumulative[m - 1];

        int[][] rgb = new int[n][];
        for (int i = 0; i < n; i++) {
            double d = total * i / (n - 1);
            int seg = 0;
            while (seg < m - 2 && cumulative[seg + 1] < d) {
                seg++;
            }
            double segLen = cumulative[seg + 1] - cumulative[seg];
            double f = (segLen > 0.0) ? (d - cumulative[seg]) / segLen : 0.0;
            double[] p = new double[3];
            for (int k = 0; k < 3; k++) {
                p[k] = lab[seg][k] + f * (lab[seg + 1][k] - lab[seg][k]);
            }
            rgb[i] = oklabToSrgb(p);
        }
        return rgb;
    }

    /**
     * 量子化で生じた重複と明度の逆転を、緑→赤→青の順に +1 して直す。
     * 相対輝度（WCAG）とグレースケール値（BT.601）の両方が狭義単調に
     * なるまで繰り返す。戻り値は +1 の総回数である。
     */
    private static int repairQuantization(int[][] rgb) {
        int repairs = 0;
        for (int i = 1; i < rgb.length; i++) {
            while (sameColor(rgb[i], rgb[i - 1])
                    || gray601(rgb[i]) <= gray601(rgb[i - 1])
                    || relativeLuminance(rgb[i])
                            <= relativeLuminance(rgb[i - 1])) {
                if (rgb[i][1] < 255) {
                    rgb[i][1]++;
                } else if (rgb[i][0] < 255) {
                    rgb[i][0]++;
                } else if (rgb[i][2] < 255) {
                    rgb[i][2]++;
                } else {
                    throw new IllegalStateException(
                            "cannot repair quantization at index " + i);
                }
                repairs++;
            }
        }
        return repairs;
    }

    /** 成分 channel が他2成分に対して最も優位な色の添字。 */
    private static int mostDominant(int[][] rgb, int channel) {
        int best = 0;
        int bestDominance = Integer.MIN_VALUE;
        for (int i = 0; i < rgb.length; i++) {
            int other = Math.max(rgb[i][(channel + 1) % 3],
                                 rgb[i][(channel + 2) % 3]);
            int dominance = rgb[i][channel] - other;
            if (dominance > bestDominance) {
                bestDominance = dominance;
                best = i;
            }
        }
        return best;
    }

    private static boolean sameColor(int[] a, int[] b) {
        return a[0] == b[0] && a[1] == b[1] && a[2] == b[2];
    }

    private static double gray601(int[] c) {
        return 0.299 * c[0] + 0.587 * c[1] + 0.114 * c[2];
    }

    private static double relativeLuminance(int[] c) {
        return 0.2126 * srgbToLinear(c[0] / 255.0)
                + 0.7152 * srgbToLinear(c[1] / 255.0)
                + 0.0722 * srgbToLinear(c[2] / 255.0);
    }

    private static double distance(double[] a, double[] b) {
        double dx = a[0] - b[0];
        double dy = a[1] - b[1];
        double dz = a[2] - b[2];
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    // --- sRGB <-> OKLab 変換（Björn Ottosson の定義） ---

    private static double srgbToLinear(double c) {
        return (c <= 0.04045) ? c / 12.92
                : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    private static int linearToSrgb255(double c) {
        double clamped = Math.max(0.0, Math.min(1.0, c));
        double v = (clamped <= 0.0031308) ? 12.92 * clamped
                : 1.055 * Math.pow(clamped, 1.0 / 2.4) - 0.055;
        return (int) Math.round(v * 255.0);
    }

    private static double[] srgbToOklab(int[] c) {
        double r = srgbToLinear(c[0] / 255.0);
        double g = srgbToLinear(c[1] / 255.0);
        double b = srgbToLinear(c[2] / 255.0);
        double l = Math.cbrt(0.4122214708 * r + 0.5363325363 * g
                + 0.0514459929 * b);
        double m = Math.cbrt(0.2119034982 * r + 0.6806995451 * g
                + 0.1073969566 * b);
        double s = Math.cbrt(0.0883024619 * r + 0.2817188376 * g
                + 0.6299787005 * b);
        return new double[] {
            0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
            1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
        };
    }

    private static int[] oklabToSrgb(double[] lab) {
        double l = lab[0] + 0.3963377774 * lab[1] + 0.2158037573 * lab[2];
        double m = lab[0] - 0.1055613458 * lab[1] - 0.0638541728 * lab[2];
        double s = lab[0] - 0.0894841775 * lab[1] - 1.2914855480 * lab[2];
        l = l * l * l;
        m = m * m * m;
        s = s * s * s;
        double r = +4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s;
        double g = -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s;
        double b = -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s;
        return new int[] {
            linearToSrgb255(r), linearToSrgb255(g), linearToSrgb255(b),
        };
    }
}
